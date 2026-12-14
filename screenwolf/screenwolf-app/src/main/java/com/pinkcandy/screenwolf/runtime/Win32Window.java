package com.pinkcandy.screenwolf.runtime;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Windows 窗口辅助
 *
 * <p>实体窗口是置顶的透明无边框窗口，如果按普通窗口处理，显示或点击时会被系统激活并抢走键盘焦点，
 * 导致用户无法在其他程序中打字；反复把窗口置前还会造成窗口闪烁。本类通过 JDK 的 Foreign Function
 * &amp; Memory API 直接调用 user32，实现两件事：</p>
 * <ul>
 *   <li>给实体窗口加上 WS_EX_NOACTIVATE 与 WS_EX_TOOLWINDOW 扩展样式，使它显示或被点击时都不激活、
 *       不进入任务栏与 Alt+Tab 列表</li>
 *   <li>用 SetWindowPos 的 SWP_NOACTIVATE 重新排列实体窗口的层叠顺序，不触发焦点变化，因此不会闪烁</li>
 * </ul>
 *
 * <p>非 Windows 平台或本地调用失败时所有方法安全降级：找不到句柄返回 0，调用方回退到 JavaFX 的常规做法。</p>
 */
final class Win32Window {
    // 窗口扩展样式索引
    private static final int GWL_EXSTYLE = -20;
    // 窗口排列时插入到最上层
    private static final long HWND_TOP = 0L;
    // 不激活窗口
    private static final long WS_EX_NOACTIVATE = 0x08000000L;
    // 工具窗口，不出现在任务栏与 Alt+Tab
    private static final long WS_EX_TOOLWINDOW = 0x00000080L;
    // 应用窗口，需要清除以免出现在任务栏
    private static final long WS_EX_APPWINDOW = 0x00040000L;
    // 枚举窗口时获取 Z 序中的下一个窗口
    private static final int GW_HWNDNEXT = 2;
    // SetWindowPos 标志：保持位置、大小，不改变 Z 序，不激活，不改变所有者 Z 序，刷新框架
    private static final int SWP_FLAGS_NO_ACTIVATE = 0x0001 | 0x0002 | 0x0004 | 0x0010 | 0x0020 | 0x0200;
    // SetWindowPos 标志：移动 Z 序时不激活窗口
    private static final int SWP_FLAGS_Z_ORDER = 0x0001 | 0x0002 | 0x0010 | 0x0200;
    // 单次枚举窗口的最大数量，防止异常情况下死循环
    private static final int MAX_WINDOW_WALK = 4096;
    // 读取窗口标题的字符缓冲区长度
    private static final int TITLE_BUFFER_CHARS = 512;

    // 当前进程号，只处理本进程创建的窗口
    private static final long PROCESS_ID = ProcessHandle.current().pid();
    // 已接管的实体窗口句柄，用于判断当前前台窗口是否属于实体窗口
    private static final Set<Long> ENTITY_HANDLES = ConcurrentHashMap.newKeySet();
    // 本地函数句柄集合，初始化失败时为 null
    private static final Api API = load();

    /**
     * 本地函数句柄集合
     *
     * 集中保存 user32 中需要的函数句柄，避免调用处重复查找
     */
    private static final class Api {
        // 获取当前前台窗口
        private final MethodHandle getForegroundWindow;
        // 设置前台窗口
        private final MethodHandle setForegroundWindow;
        // 获取 Z 序最上层窗口
        private final MethodHandle getTopWindow;
        // 获取相邻窗口
        private final MethodHandle getWindow;
        // 读取窗口标题
        private final MethodHandle getWindowText;
        // 读取窗口所属进程
        private final MethodHandle getWindowThreadProcessId;
        // 读取窗口扩展样式
        private final MethodHandle getWindowLongPtr;
        // 设置窗口扩展样式
        private final MethodHandle setWindowLongPtr;
        // 调整窗口位置与 Z 序
        private final MethodHandle setWindowPos;
        // 判断窗口是否可见
        private final MethodHandle isWindowVisible;

        /**
         * 创建实例
         * 保存全部函数句柄
         */
        private Api(
            MethodHandle getForegroundWindow,
            MethodHandle setForegroundWindow,
            MethodHandle getTopWindow,
            MethodHandle getWindow,
            MethodHandle getWindowText,
            MethodHandle getWindowThreadProcessId,
            MethodHandle getWindowLongPtr,
            MethodHandle setWindowLongPtr,
            MethodHandle setWindowPos,
            MethodHandle isWindowVisible
        ) {
            this.getForegroundWindow = getForegroundWindow;
            this.setForegroundWindow = setForegroundWindow;
            this.getTopWindow = getTopWindow;
            this.getWindow = getWindow;
            this.getWindowText = getWindowText;
            this.getWindowThreadProcessId = getWindowThreadProcessId;
            this.getWindowLongPtr = getWindowLongPtr;
            this.setWindowLongPtr = setWindowLongPtr;
            this.setWindowPos = setWindowPos;
            this.isWindowVisible = isWindowVisible;
        }
    }

    /**
     * 禁止实例化
     * 工具类，不允许实例化
     */
    private Win32Window() {
    }

    /**
     * 加载本地函数
     * 仅 Windows 平台尝试加载 user32，其余平台或加载失败返回 null
     */
    private static Api load() {
        String os = System.getProperty("os.name", "");
        if (!os.toLowerCase(Locale.ROOT).contains("win")) {
            return null;
        }
        try {
            Linker linker = Linker.nativeLinker();
            SymbolLookup user32 = SymbolLookup.libraryLookup("user32", Arena.global());
            Api api = new Api(
                linker.downcallHandle(
                    user32.find("GetForegroundWindow").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_LONG)
                ),
                linker.downcallHandle(
                    user32.find("SetForegroundWindow").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG)
                ),
                linker.downcallHandle(
                    user32.find("GetTopWindow").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG)
                ),
                linker.downcallHandle(
                    user32.find("GetWindow").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT)
                ),
                linker.downcallHandle(
                    user32.find("GetWindowTextW").orElseThrow(),
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT
                    )
                ),
                linker.downcallHandle(
                    user32.find("GetWindowThreadProcessId").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS)
                ),
                linker.downcallHandle(
                    user32.find("GetWindowLongPtrW").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT)
                ),
                linker.downcallHandle(
                    user32.find("SetWindowLongPtrW").orElseThrow(),
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_LONG
                    )
                ),
                linker.downcallHandle(
                    user32.find("SetWindowPos").orElseThrow(),
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT
                    )
                ),
                linker.downcallHandle(
                    user32.find("IsWindowVisible").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG)
                )
            );
            return api;
        } catch (Throwable error) {
            System.err.println("[screenwolf] Windows 窗口辅助不可用，实体窗口将回退为普通窗口：" + error);
            return null;
        }
    }

    /**
     * 判断是否可用
     * Windows 本地函数已成功加载时为真
     */
    static boolean available() {
        return API != null;
    }

    /**
     * 记录当前前台窗口
     * 在显示实体窗口之前调用，若显示过程抢走了焦点，接管后会恢复到该窗口
     */
    static long captureForeground() {
        Api api = API;
        if (api == null) {
            return 0L;
        }
        try {
            Object value = api.getForegroundWindow.invokeWithArguments();
            return value instanceof Long handle ? handle : 0L;
        } catch (Throwable error) {
            return 0L;
        }
    }

    /**
     * 接管窗口
     * 按标题查找本进程的可见顶层窗口，设置不激活与工具窗口样式，并在抢走焦点时恢复之前的前台窗口。
     * 返回找到的窗口句柄，找不到或平台不支持时返回 0
     */
    static long adopt(String title, long previousForeground) {
        Api api = API;
        if (api == null || title == null || title.isEmpty()) {
            return 0L;
        }
        try {
            long handle = findWindow(api, title);
            if (handle == 0L) {
                return 0L;
            }
            ENTITY_HANDLES.add(handle);
            long style = (long) api.getWindowLongPtr.invokeWithArguments(handle, GWL_EXSTYLE);
            long updated = (style & ~WS_EX_APPWINDOW) | WS_EX_NOACTIVATE | WS_EX_TOOLWINDOW;
            if (updated != style) {
                api.setWindowLongPtr.invokeWithArguments(handle, GWL_EXSTYLE, updated);
                api.setWindowPos.invokeWithArguments(
                    handle, 0L, 0, 0, 0, 0, SWP_FLAGS_NO_ACTIVATE
                );
            }
            long current = (long) api.getForegroundWindow.invokeWithArguments();
            if (previousForeground != 0L
                && current != previousForeground
                && (current == handle || ENTITY_HANDLES.contains(current))) {
                api.setForegroundWindow.invokeWithArguments(previousForeground);
            }
            return handle;
        } catch (Throwable error) {
            return 0L;
        }
    }

    /**
     * 释放窗口句柄
     * 窗口关闭后从已接管集合中移除
     */
    static void release(long handle) {
        if (handle != 0L) {
            ENTITY_HANDLES.remove(handle);
        }
    }

    /**
     * 读取窗口扩展样式
     * 返回原生窗口的扩展样式位，供诊断窗口是否已设置为不激活
     */
    static long extendedStyle(long handle) {
        Api api = API;
        if (api == null || handle == 0L) {
            return 0L;
        }
        try {
            return (long) api.getWindowLongPtr.invokeWithArguments(handle, GWL_EXSTYLE);
        } catch (Throwable error) {
            return 0L;
        }
    }

    /**
     * 检查实体窗口的层叠顺序
     * handlesTopToBottom 为期望的从上到下顺序。遍历系统顶层窗口，只比较这些实体窗口之间的相对顺序，
     * 忽略其他程序的窗口；全部匹配返回真
     */
    static boolean isOrdered(long... handlesTopToBottom) {
        Api api = API;
        if (api == null || handlesTopToBottom == null || handlesTopToBottom.length == 0) {
            return true;
        }
        for (long handle : handlesTopToBottom) {
            if (handle == 0L) {
                return true;
            }
        }
        try {
            List<Long> seen = new ArrayList<>(handlesTopToBottom.length);
            long handle = (long) api.getTopWindow.invokeWithArguments(0L);
            int walked = 0;
            while (handle != 0L && walked++ < MAX_WINDOW_WALK) {
                if ((int) api.isWindowVisible.invokeWithArguments(handle) != 0) {
                    for (long expected : handlesTopToBottom) {
                        if (expected == handle) {
                            seen.add(handle);
                            break;
                        }
                    }
                }
                handle = (long) api.getWindow.invokeWithArguments(handle, GW_HWNDNEXT);
            }
            if (seen.size() != handlesTopToBottom.length) {
                return false;
            }
            for (int i = 0; i < handlesTopToBottom.length; i++) {
                if (seen.get(i) != handlesTopToBottom[i]) {
                    return false;
                }
            }
            return true;
        } catch (Throwable error) {
            return true;
        }
    }

    /**
     * 把窗口移到实体窗口的最上层
     * 使用 SWP_NOACTIVATE 调整 Z 序，不激活窗口也不会改变键盘焦点
     */
    static boolean moveToTop(long handle) {
        Api api = API;
        if (api == null || handle == 0L) {
            return false;
        }
        try {
            int result = (int) api.setWindowPos.invokeWithArguments(
                handle, HWND_TOP, 0, 0, 0, 0, SWP_FLAGS_Z_ORDER
            );
            return result != 0;
        } catch (Throwable error) {
            return false;
        }
    }

    /**
     * 按标题查找本进程的可见顶层窗口
     * 从 Z 序最上层开始遍历全部顶层窗口，匹配进程号与窗口标题
     */
    private static long findWindow(Api api, String title) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment titleBuffer = arena.allocate((long) TITLE_BUFFER_CHARS * 2L);
            MemorySegment pidBuffer = arena.allocate(ValueLayout.JAVA_INT);
            long handle = (long) api.getTopWindow.invokeWithArguments(0L);
            int walked = 0;
            while (handle != 0L && walked++ < MAX_WINDOW_WALK) {
                if ((int) api.isWindowVisible.invokeWithArguments(handle) != 0) {
                    pidBuffer.set(ValueLayout.JAVA_INT, 0, 0);
                    api.getWindowThreadProcessId.invokeWithArguments(handle, pidBuffer);
                    if (pidBuffer.get(ValueLayout.JAVA_INT, 0) == PROCESS_ID) {
                        int length = (int) api.getWindowText.invokeWithArguments(
                            handle, titleBuffer, TITLE_BUFFER_CHARS
                        );
                        if (length > 0) {
                            String text = new String(
                                titleBuffer.asSlice(0, (long) length * 2L).toArray(ValueLayout.JAVA_BYTE),
                                StandardCharsets.UTF_16LE
                            );
                            if (title.equals(text)) {
                                return handle;
                            }
                        }
                    }
                }
                handle = (long) api.getWindow.invokeWithArguments(handle, GW_HWNDNEXT);
            }
        }
        return 0L;
    }
}
