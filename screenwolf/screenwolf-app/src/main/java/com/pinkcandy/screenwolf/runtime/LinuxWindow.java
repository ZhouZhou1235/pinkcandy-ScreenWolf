package com.pinkcandy.screenwolf.runtime;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Linux X11 窗口辅助
 *
 * <p>通过 Xlib / Xext 完成三件事：按标题找到本进程的顶层窗口、把实体与弹出窗口标记为不出现在任务栏的覆盖窗口、
 * 以及按当前帧的透明像素设置 XShape 输入区域，实现鼠标穿透。非 X11 环境（例如没有 DISPLAY 或缺少本地库）安全降级。</p>
 */
public final class LinuxWindow {
    // X11 顶层窗口与 XShape 输入区域相关的常量
    private static final int SHAPE_INPUT = 2;
    private static final int SHAPE_SET = 0;
    private static final int SHAPE_YX_BANDED = 3;
    // XChangeProperty 的 PropModeReplace
    private static final int PROP_MODE_REPLACE = 0;
    // _NET_WM_STATE 客户端消息的添加动作
    private static final long NET_WM_STATE_ADD = 1L;
    // 应用自身发起的窗口状态请求
    private static final long SOURCE_APPLICATION = 1L;
    // SubstructureRedirectMask | SubstructureNotifyMask，发送给根窗口的 EWMH 客户端消息使用
    private static final long SUBSTRUCTURE_MASK = 0x00180000L;
    // 单次遍历窗口树允许的最大节点数，避免异常情况下长时间递归
    private static final int MAX_WINDOWS = 8192;

    /**
     * 窗口角色
     *
     * <p>决定给窗口设置的 _NET_WM_WINDOW_TYPE 类型。</p>
     */
    public enum Role {
        // 桌宠与物品窗口
        ENTITY,
        // 宠物气泡
        BUBBLE,
        // 托盘与宠物右键菜单
        MENU
    }

    // 本地函数句柄集合，加载失败时为 null
    private static final Api API = load();
    // Xlib 连接不是线程安全的，所有调用在这里串行化
    private static final Object LOCK = new Object();
    // 原子缓存，避免重复调用 XInternAtom
    private static final Map<String, Long> ATOMS = new HashMap<>();
    // 当前进程号，用于优先匹配本进程的窗口
    private static final long PROCESS_ID = ProcessHandle.current().pid();

    /**
     * 本地函数句柄集合
     *
     * <p>集中保存 Xlib 与 Xext 中需要的函数句柄。</p>
     */
    private static final class Api {
        private final MemorySegment display;
        private final MethodHandle rootWindow;
        private final MethodHandle queryPointer;
        private final MethodHandle queryTree;
        private final MethodHandle getWindowProperty;
        private final MethodHandle changeProperty;
        private final MethodHandle internAtom;
        private final MethodHandle sendEvent;
        private final MethodHandle raiseWindow;
        private final MethodHandle flush;
        private final MethodHandle free;
        private final MethodHandle shapeCombineRectangles;

        private Api(
            MemorySegment display,
            MethodHandle rootWindow,
            MethodHandle queryPointer,
            MethodHandle queryTree,
            MethodHandle getWindowProperty,
            MethodHandle changeProperty,
            MethodHandle internAtom,
            MethodHandle sendEvent,
            MethodHandle raiseWindow,
            MethodHandle flush,
            MethodHandle free,
            MethodHandle shapeCombineRectangles
        ) {
            this.display = display;
            this.rootWindow = rootWindow;
            this.queryPointer = queryPointer;
            this.queryTree = queryTree;
            this.getWindowProperty = getWindowProperty;
            this.changeProperty = changeProperty;
            this.internAtom = internAtom;
            this.sendEvent = sendEvent;
            this.raiseWindow = raiseWindow;
            this.flush = flush;
            this.free = free;
            this.shapeCombineRectangles = shapeCombineRectangles;
        }
    }

    /**
     * 禁止实例化
     * 工具类，不允许实例化
     */
    private LinuxWindow() {
    }

    /**
     * 加载本地函数
     * 仅 Linux 且设置了 DISPLAY 时尝试打开 X11 连接并解析所需符号，其余情况返回 null
     */
    private static Api load() {
        String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (!os.contains("linux")) {
            return null;
        }
        String displayName = System.getenv("DISPLAY");
        if (displayName == null || displayName.isBlank()) {
            return null;
        }
        try {
            Linker linker = Linker.nativeLinker();
            SymbolLookup x11 = SymbolLookup.libraryLookup("libX11.so.6", Arena.global());
            SymbolLookup xext = SymbolLookup.libraryLookup("libXext.so.6", Arena.global());
            MethodHandle openDisplay = linker.downcallHandle(
                x11.find("XOpenDisplay").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS)
            );
            MemorySegment display = (MemorySegment) openDisplay.invokeWithArguments(MemorySegment.NULL);
            if (display == null || display.address() == 0L) {
                return null;
            }
            return new Api(
                display,
                linker.downcallHandle(
                    x11.find("XDefaultRootWindow").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS)
                ),
                linker.downcallHandle(
                    x11.find("XQueryPointer").orElseThrow(),
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS
                    )
                ),
                linker.downcallHandle(
                    x11.find("XQueryTree").orElseThrow(),
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS
                    )
                ),
                linker.downcallHandle(
                    x11.find("XGetWindowProperty").orElseThrow(),
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS
                    )
                ),
                linker.downcallHandle(
                    x11.find("XChangeProperty").orElseThrow(),
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT
                    )
                ),
                linker.downcallHandle(
                    x11.find("XInternAtom").orElseThrow(),
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_LONG,
                        ValueLayout.ADDRESS,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT
                    )
                ),
                linker.downcallHandle(
                    x11.find("XSendEvent").orElseThrow(),
                    FunctionDescriptor.of(
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.ADDRESS
                    )
                ),
                linker.downcallHandle(
                    x11.find("XRaiseWindow").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_LONG)
                ),
                linker.downcallHandle(
                    x11.find("XFlush").orElseThrow(),
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS)
                ),
                linker.downcallHandle(
                    x11.find("XFree").orElseThrow(),
                    FunctionDescriptor.ofVoid(ValueLayout.ADDRESS)
                ),
                linker.downcallHandle(
                    xext.find("XShapeCombineRectangles").orElseThrow(),
                    FunctionDescriptor.ofVoid(
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_LONG,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.ADDRESS,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT,
                        ValueLayout.JAVA_INT
                    )
                )
            );
        } catch (Throwable error) {
            System.err.println("[screenwolf] Linux X11 窗口辅助不可用：" + error);
            return null;
        }
    }

    /**
     * 判断是否可用
     * X11 本地库加载成功时为真
     */
    public static boolean available() {
        return API != null;
    }

    /**
     * 接管窗口
     * 按标题查找本进程的顶层窗口，设置窗口类型并请求窗口管理器跳过任务栏与分页器。
     * 返回窗口 XID，找不到时返回 0
     */
    public static long adopt(String title, Role role) {
        Api api = API;
        if (api == null || title == null || title.isEmpty()) {
            return 0L;
        }
        synchronized (LOCK) {
            try {
                long root = rootWindow(api);
                if (root == 0L) {
                    return 0L;
                }
                long window = findWindow(api, root, title, 0, new int[] {0});
                if (window == 0L) {
                    return 0L;
                }
                configureWindow(api, root, window, role);
                return window;
            } catch (Throwable error) {
                return 0L;
            }
        }
    }

    /**
     * 检查实体窗口的层叠顺序
     * handlesTopToBottom 为期望的从上到下顺序。把每个客户窗口换算到根窗口下的顶层窗口后，
     * 按根窗口子窗口的堆叠顺序比较相对次序；无法确定时返回 true 以避免反复重排
     */
    public static boolean isOrderedTopToBottom(long... handlesTopToBottom) {
        Api api = API;
        if (api == null || handlesTopToBottom == null || handlesTopToBottom.length <= 1) {
            return true;
        }
        synchronized (LOCK) {
            try {
                long root = rootWindow(api);
                if (root == 0L) {
                    return true;
                }
                long[] stack = children(api, root);
                if (stack == null || stack.length == 0) {
                    return true;
                }
                Map<Long, Integer> positions = new HashMap<>();
                for (int i = 0; i < stack.length; i++) {
                    positions.put(stack[i], i);
                }
                int previous = Integer.MAX_VALUE;
                for (long handle : handlesTopToBottom) {
                    if (handle == 0L) {
                        return true;
                    }
                    long topLevel = topLevelWindow(api, handle, root);
                    Integer position = positions.get(topLevel);
                    if (position == null) {
                        return true;
                    }
                    if (position >= previous) {
                        return false;
                    }
                    previous = position;
                }
                return true;
            } catch (Throwable error) {
                return true;
            }
        }
    }

    /**
     * 取根窗口下的顶层窗口
     * 从客户窗口沿父窗口向上查找，直到父窗口为根窗口；找不到时返回 0
     */
    private static long topLevelWindow(Api api, long window, long root) throws Throwable {
        long current = window;
        for (int depth = 0; depth < 32; depth++) {
            long parent = parentOf(api, current);
            if (parent == 0L) {
                return 0L;
            }
            if (parent == root) {
                return current;
            }
            current = parent;
        }
        return 0L;
    }

    /**
     * 读取父窗口
     * XQueryTree 返回的父窗口句柄，读取后释放子窗口列表
     */
    private static long parentOf(Api api, long window) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment root = arena.allocate(ValueLayout.JAVA_LONG);
            MemorySegment parent = arena.allocate(ValueLayout.JAVA_LONG);
            MemorySegment childPtr = arena.allocate(ValueLayout.ADDRESS);
            MemorySegment countPtr = arena.allocate(ValueLayout.JAVA_INT);
            int status = (int) api.queryTree.invokeWithArguments(
                api.display, window, root, parent, childPtr, countPtr
            );
            if (status == 0) {
                return 0L;
            }
            MemorySegment pointer = childPtr.get(ValueLayout.ADDRESS, 0);
            try {
                return parent.get(ValueLayout.JAVA_LONG, 0);
            } finally {
                if (pointer.address() != 0L) {
                    api.free.invokeWithArguments(pointer);
                }
            }
        }
    }

    /**
     * 把窗口提升到最上层
     * 直接调用 XRaiseWindow，不改变键盘焦点；句柄无效时返回 false
     */
    public static boolean raise(long window) {
        Api api = API;
        if (api == null || window == 0L) {
            return false;
        }
        synchronized (LOCK) {
            try {
                Object result = api.raiseWindow.invokeWithArguments(api.display, window);
                api.flush.invokeWithArguments(api.display);
                return result instanceof Integer value && value != 0;
            } catch (Throwable error) {
                return false;
            }
        }
    }

    /**
     * 查询全局鼠标位置
     * 在 X11 会话下通过 XQueryPointer 读取根窗口指针坐标；XWayland 下只有指针位于 X11 窗口上时坐标才会更新，
     * 因此 Wayland 会话还需要桌面环境提供的指针来源。不可用时返回 null
     */
    public static double[] pointerPosition() {
        Api api = API;
        if (api == null) {
            return null;
        }
        synchronized (LOCK) {
            try {
                long root = rootWindow(api);
                if (root == 0L) {
                    return null;
                }
                try (Arena arena = Arena.ofConfined()) {
                    MemorySegment rootReturn = arena.allocate(ValueLayout.JAVA_LONG);
                    MemorySegment childReturn = arena.allocate(ValueLayout.JAVA_LONG);
                    MemorySegment rootX = arena.allocate(ValueLayout.JAVA_INT);
                    MemorySegment rootY = arena.allocate(ValueLayout.JAVA_INT);
                    MemorySegment winX = arena.allocate(ValueLayout.JAVA_INT);
                    MemorySegment winY = arena.allocate(ValueLayout.JAVA_INT);
                    MemorySegment mask = arena.allocate(ValueLayout.JAVA_INT);
                    Object result = api.queryPointer.invokeWithArguments(
                        api.display,
                        root,
                        rootReturn,
                        childReturn,
                        rootX,
                        rootY,
                        winX,
                        winY,
                        mask
                    );
                    if (result instanceof Integer value && value != 0) {
                        return new double[] {
                            rootX.get(ValueLayout.JAVA_INT, 0),
                            rootY.get(ValueLayout.JAVA_INT, 0)
                        };
                    }
                }
            } catch (Throwable ignored) {
                // 查询失败时由调用方回退到其它指针来源
            }
        }
        return null;
    }

    /**
     * 设置输入区域
     * rectangles 依次为 x、y、宽、高四个整数一组的矩形列表，只有矩形覆盖的像素接收鼠标事件；
     * 传入空列表时整个窗口鼠标穿透
     */
    public static void setInputShape(long window, int[] rectangles) {
        Api api = API;
        if (api == null || window == 0L) {
            return;
        }
        int count = rectangles == null ? 0 : rectangles.length / 4;
        synchronized (LOCK) {
            try (Arena arena = Arena.ofConfined()) {
                MemorySegment segment = MemorySegment.NULL;
                if (count > 0) {
                    segment = arena.allocate((long) count * 8L);
                    for (int i = 0; i < count; i++) {
                        long offset = (long) i * 8L;
                        segment.set(ValueLayout.JAVA_SHORT, offset, (short) rectangles[i * 4]);
                        segment.set(ValueLayout.JAVA_SHORT, offset + 2L, (short) rectangles[i * 4 + 1]);
                        segment.set(ValueLayout.JAVA_SHORT, offset + 4L, (short) rectangles[i * 4 + 2]);
                        segment.set(ValueLayout.JAVA_SHORT, offset + 6L, (short) rectangles[i * 4 + 3]);
                    }
                }
                api.shapeCombineRectangles.invokeWithArguments(
                    api.display,
                    window,
                    SHAPE_INPUT,
                    0,
                    0,
                    segment,
                    count,
                    SHAPE_SET,
                    SHAPE_YX_BANDED
                );
                api.flush.invokeWithArguments(api.display);
            } catch (Throwable ignored) {
                // 形状设置失败时保持原状，实体仍可显示
            }
        }
    }

    /**
     * 读取根窗口
     * 返回当前默认屏幕的根窗口
     */
    private static long rootWindow(Api api) throws Throwable {
        Object value = api.rootWindow.invokeWithArguments(api.display);
        return value instanceof Long root ? root : 0L;
    }

    /**
     * 设置窗口类型与跳过任务栏状态
     * _NET_WM_WINDOW_TYPE 直接写入属性，_NET_WM_STATE 通过发给根窗口的客户端消息请求窗口管理器添加
     */
    private static void configureWindow(Api api, long root, long window, Role role) throws Throwable {
        String typeAtomName = role == Role.MENU ? "_NET_WM_WINDOW_TYPE_POPUP_MENU" : "_NET_WM_WINDOW_TYPE_UTILITY";
        long typeProperty = atom(api, "_NET_WM_WINDOW_TYPE");
        long typeAtom = atom(api, typeAtomName);
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment data = arena.allocate(8L);
            data.set(ValueLayout.JAVA_LONG, 0, typeAtom);
            api.changeProperty.invokeWithArguments(
                api.display,
                window,
                typeProperty,
                4L,
                32,
                PROP_MODE_REPLACE,
                data,
                1
            );
        }
        long stateProperty = atom(api, "_NET_WM_STATE");
        long skipTaskbar = atom(api, "_NET_WM_STATE_SKIP_TASKBAR");
        long skipPager = atom(api, "_NET_WM_STATE_SKIP_PAGER");
        sendStateMessage(api, root, window, stateProperty, skipTaskbar, skipPager);
        api.flush.invokeWithArguments(api.display);
    }

    /**
     * 发送 _NET_WM_STATE 客户端消息
     * 请求窗口管理器给窗口添加两个状态；按 XClientMessageEvent 在 64 位平台上的布局填充 96 字节
     */
    private static void sendStateMessage(
        Api api,
        long root,
        long window,
        long stateProperty,
        long firstState,
        long secondState
    ) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment event = arena.allocate(96L);
            event.set(ValueLayout.JAVA_INT, 0L, 33); // ClientMessage
            event.set(ValueLayout.JAVA_LONG, 8L, 0L);
            event.set(ValueLayout.JAVA_INT, 16L, 1); // send_event = True
            event.set(ValueLayout.JAVA_LONG, 24L, api.display.address());
            event.set(ValueLayout.JAVA_LONG, 32L, window);
            event.set(ValueLayout.JAVA_LONG, 40L, stateProperty);
            event.set(ValueLayout.JAVA_INT, 48L, 32);
            event.set(ValueLayout.JAVA_LONG, 56L, NET_WM_STATE_ADD);
            event.set(ValueLayout.JAVA_LONG, 64L, firstState);
            event.set(ValueLayout.JAVA_LONG, 72L, secondState);
            event.set(ValueLayout.JAVA_LONG, 80L, SOURCE_APPLICATION);
            api.sendEvent.invokeWithArguments(api.display, root, 0, SUBSTRUCTURE_MASK, event);
        }
    }

    /**
     * 查找窗口
     * 深度优先遍历窗口树，比较窗口标题并优先匹配 _NET_WM_PID 等于当前进程的窗口
     */
    private static long findWindow(Api api, long parent, String title, int depth, int[] visited) throws Throwable {
        if (depth > 16 || visited[0] >= MAX_WINDOWS) {
            return 0L;
        }
        long[] children = children(api, parent);
        if (children == null) {
            return 0L;
        }
        long fallback = 0L;
        for (long child : children) {
            visited[0]++;
            if (visited[0] >= MAX_WINDOWS) {
                break;
            }
            String windowTitle = readStringProperty(api, child, atom(api, "_NET_WM_NAME"), 0L);
            if (windowTitle == null) {
                windowTitle = readStringProperty(api, child, 39L, 0L); // XA_WM_NAME
            }
            if (title.equals(windowTitle)) {
                Long pid = readCardinalProperty(api, child, atom(api, "_NET_WM_PID"));
                if (pid != null && pid == PROCESS_ID) {
                    return child;
                }
                if (pid == null && fallback == 0L) {
                    fallback = child;
                }
            }
            long nested = findWindow(api, child, title, depth + 1, visited);
            if (nested != 0L) {
                return nested;
            }
        }
        return fallback;
    }

    /**
     * 读取子窗口列表
     * XQueryTree 返回的子窗口数组在读取后立即释放，返回空数组表示没有子窗口
     */
    private static long[] children(Api api, long window) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment root = arena.allocate(ValueLayout.JAVA_LONG);
            MemorySegment parent = arena.allocate(ValueLayout.JAVA_LONG);
            MemorySegment childPtr = arena.allocate(ValueLayout.ADDRESS);
            MemorySegment countPtr = arena.allocate(ValueLayout.JAVA_INT);
            int status = (int) api.queryTree.invokeWithArguments(
                api.display, window, root, parent, childPtr, countPtr
            );
            if (status == 0) {
                return null;
            }
            MemorySegment pointer = childPtr.get(ValueLayout.ADDRESS, 0);
            int count = countPtr.get(ValueLayout.JAVA_INT, 0);
            long[] result = new long[Math.max(0, count)];
            try {
                if (count > 0 && pointer.address() != 0L) {
                    MemorySegment array = pointer.reinterpret((long) count * 8L);
                    for (int i = 0; i < count; i++) {
                        result[i] = array.getAtIndex(ValueLayout.JAVA_LONG, i);
                    }
                }
            } finally {
                if (pointer.address() != 0L) {
                    api.free.invokeWithArguments(pointer);
                }
            }
            return result;
        }
    }

    /**
     * 读取字符串属性
     * 返回 UTF-8 文本；属性不存在、格式不是 8 位或为空时返回 null
     */
    private static String readStringProperty(Api api, long window, long property, long requiredType) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment actualType = arena.allocate(ValueLayout.JAVA_LONG);
            MemorySegment actualFormat = arena.allocate(ValueLayout.JAVA_INT);
            MemorySegment count = arena.allocate(ValueLayout.JAVA_LONG);
            MemorySegment bytesAfter = arena.allocate(ValueLayout.JAVA_LONG);
            MemorySegment dataPtr = arena.allocate(ValueLayout.ADDRESS);
            int status = (int) api.getWindowProperty.invokeWithArguments(
                api.display,
                window,
                property,
                0L,
                1024L,
                0,
                requiredType,
                actualType,
                actualFormat,
                count,
                bytesAfter,
                dataPtr
            );
            if (status != 0) {
                return null;
            }
            MemorySegment pointer = dataPtr.get(ValueLayout.ADDRESS, 0);
            long length = count.get(ValueLayout.JAVA_LONG, 0);
            int format = actualFormat.get(ValueLayout.JAVA_INT, 0);
            try {
                if (pointer.address() == 0L || length <= 0 || format != 8) {
                    return null;
                }
                byte[] bytes = pointer.reinterpret(length).toArray(ValueLayout.JAVA_BYTE);
                return new String(bytes, StandardCharsets.UTF_8);
            } finally {
                if (pointer.address() != 0L) {
                    api.free.invokeWithArguments(pointer);
                }
            }
        }
    }

    /**
     * 读取 32 位整数属性
     * 用于读取 _NET_WM_PID；属性不存在或格式不是 32 位时返回 null
     */
    private static Long readCardinalProperty(Api api, long window, long property) throws Throwable {
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment actualType = arena.allocate(ValueLayout.JAVA_LONG);
            MemorySegment actualFormat = arena.allocate(ValueLayout.JAVA_INT);
            MemorySegment count = arena.allocate(ValueLayout.JAVA_LONG);
            MemorySegment bytesAfter = arena.allocate(ValueLayout.JAVA_LONG);
            MemorySegment dataPtr = arena.allocate(ValueLayout.ADDRESS);
            int status = (int) api.getWindowProperty.invokeWithArguments(
                api.display,
                window,
                property,
                0L,
                1L,
                0,
                0L,
                actualType,
                actualFormat,
                count,
                bytesAfter,
                dataPtr
            );
            if (status != 0) {
                return null;
            }
            MemorySegment pointer = dataPtr.get(ValueLayout.ADDRESS, 0);
            long length = count.get(ValueLayout.JAVA_LONG, 0);
            int format = actualFormat.get(ValueLayout.JAVA_INT, 0);
            try {
                if (pointer.address() == 0L || length <= 0 || format != 32) {
                    return null;
                }
                return pointer.reinterpret(8L).get(ValueLayout.JAVA_LONG, 0);
            } finally {
                if (pointer.address() != 0L) {
                    api.free.invokeWithArguments(pointer);
                }
            }
        }
    }

    /**
     * 读取原子
     * 按名称缓存 XInternAtom 的结果
     */
    private static long atom(Api api, String name) throws Throwable {
        Long cached = ATOMS.get(name);
        if (cached != null) {
            return cached;
        }
        try (Arena arena = Arena.ofConfined()) {
            MemorySegment cName = arena.allocateFrom(name, StandardCharsets.UTF_8);
            long value = (long) api.internAtom.invokeWithArguments(api.display, cName, 0);
            ATOMS.put(name, value);
            return value;
        }
    }
}
