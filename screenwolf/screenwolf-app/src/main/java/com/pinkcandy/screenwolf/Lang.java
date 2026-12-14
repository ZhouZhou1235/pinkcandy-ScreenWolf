package com.pinkcandy.screenwolf;

import java.util.Locale;
import java.util.Map;

/**
 * 界面文案翻译
 *
 * 支持简体中文、繁体中文与英文三种语言。
 * <p>简体中文为原文，繁体中文按对照表替换，英文由调用方成对提供。</p>
 */
final class Lang {
    // 简体中文语言代码
    static final String ZH_HANS = "zh-hans";
    // 繁体中文语言代码
    static final String ZH_HANT = "zh-hant";
    // 英文语言代码
    static final String EN = "en";

    // 简体到繁体的文案对照表，仅收录界面实际用到的条目
    private static final Map<String, String> TRADITIONAL = Map.ofEntries(
        Map.entry("屏幕有狼", "螢幕有狼"),
        Map.entry("周周制作的桌面宠物程序", "周周製作的桌面寵物程式"),
        Map.entry("大蓝狗周周", "大藍狗周周"),

        Map.entry("启动失败", "啟動失敗"),
        Map.entry("无法初始化数据目录：", "無法初始化資料目錄："),
        Map.entry("开始游戏", "開始遊戲"),
        Map.entry("结束游戏", "結束遊戲"),
        Map.entry("宠物", "寵物"),
        Map.entry("设置", "設定"),
        Map.entry("作者：", "作者："),
        Map.entry("版本：", "版本："),
        Map.entry("宠物目录尚未初始化", "寵物目錄尚未初始化"),
        Map.entry("请先打开“宠物”窗口，添加宠物 jar。宠物 jar 需要包含 pet.properties。",
            "請先開啟「寵物」視窗，新增寵物 jar。寵物 jar 需要包含 pet.properties。"),
        Map.entry("还没有可用的宠物", "還沒有可用的寵物"),
        Map.entry("请打开“宠物”窗口，勾选至少一只要游玩的宠物。",
            "請開啟「寵物」視窗，勾選至少一隻要遊玩的寵物。"),
        Map.entry("没有启用任何宠物", "沒有啟用任何寵物"),
        Map.entry("加载失败", "載入失敗"),
        Map.entry("部分宠物加载失败", "部分寵物載入失敗"),
        Map.entry("部分宠物加载失败：\n", "部分寵物載入失敗：\n"),

        Map.entry("启用", "啟用"),
        Map.entry("宠物大小", "寵物大小"),
        Map.entry("整数缩放宠物大小", "整數縮放寵物大小"),
        Map.entry("动画速度", "動畫速度"),
        Map.entry("影响全局动画速度", "影響全域動畫速度"),
        Map.entry("始终置顶", "始終置頂"),
        Map.entry("宠物始终在顶部显示", "寵物始終在頂部顯示"),
        Map.entry("自动关闭窗口", "自動關閉視窗"),
        Map.entry("开始游戏后自动关闭管理窗口", "開始遊戲後自動關閉管理視窗"),
        Map.entry("系统语言", "系統語言"),
        Map.entry("切换后立即生效", "切換後立即生效"),
        Map.entry("调试", "偵錯"),
        Map.entry("显示调试按钮和实时输出窗口", "顯示偵錯按鈕與即時輸出視窗"),
        Map.entry("调试输出", "偵錯輸出"),
        Map.entry("清空", "清除"),
        Map.entry("取消", "取消"),
        Map.entry("保存并关闭", "儲存並關閉"),
        Map.entry(" 倍", " 倍"),
        Map.entry("保存失败", "儲存失敗"),
        Map.entry("未知错误", "未知錯誤"),

        Map.entry("添加", "新增"),
        Map.entry("未知作者", "未知作者"),
        Map.entry("内置宠物", "內建寵物"),
        Map.entry("号码：", "號碼："),
        Map.entry(" 版本：", " 版本："),
        Map.entry(" 作者：", " 作者："),
        Map.entry("删除选中", "刪除選取"),
        Map.entry("打开目录", "開啟目錄"),
        Map.entry("刷新", "重新整理"),
        Map.entry("关闭", "關閉"),
        Map.entry("还没有宠物", "還沒有寵物"),
        Map.entry("点击右上角“添加宠物”，导入一个宠物 jar",
            "點擊右上角「新增寵物」，匯入一個寵物 jar"),
        Map.entry("选择宠物 jar", "選擇寵物 jar"),
        Map.entry("宠物 jar (*.jar)", "寵物 jar (*.jar)"),
        Map.entry("添加失败", "新增失敗"),
        Map.entry("删除失败", "刪除失敗"),
        Map.entry("请先选中一只宠物", "請先選取一隻寵物"),
        Map.entry("无法删除", "無法刪除"),
        Map.entry("内置宠物不能删除", "內建寵物不能刪除"),
        Map.entry("删除宠物", "刪除寵物"),
        Map.entry("确定删除 \"%s\"？\njar 文件会从 %s 中删除。",
            "確定刪除 \"%s\"？\njar 檔案會從 %s 中刪除。"),
        Map.entry("无法打开", "無法開啟"),
        Map.entry("当前系统不支持打开文件夹", "目前系統不支援開啟資料夾"),
        Map.entry("共 %d 只宠物，已启用 %d 只", "共 %d 隻寵物，已啟用 %d 隻"),

        Map.entry("物品", "物品"),
        Map.entry("实体目录尚未初始化", "實體目錄尚未初始化"),
        Map.entry("部分实体加载失败", "部分實體載入失敗"),
        Map.entry("部分实体加载失败：\n", "部分實體載入失敗：\n"),
        Map.entry("内置物品", "內建物品"),
        Map.entry("背景物品", "背景物品"),
        Map.entry("覆盖物品", "覆蓋物品"),
        Map.entry("可交互", "可互動"),
        Map.entry("装饰", "裝飾"),
        Map.entry("放置", "放置"),
        Map.entry("放置失败", "放置失敗"),
        Map.entry("还没有物品", "還沒有物品"),
        Map.entry("点击右上角“添加物品”，导入一个物品 jar",
            "點擊右上角「新增物品」，匯入一個物品 jar"),
        Map.entry("选择物品 jar", "選擇物品 jar"),
        Map.entry("物品 jar (*.jar)", "物品 jar (*.jar)"),
        Map.entry("请先选中一个物品", "請先選取一個物品"),
        Map.entry("内置物品不能删除", "內建物品不能刪除"),
        Map.entry("删除物品", "刪除物品"),
        Map.entry("共 %d 个物品，已放置 %d 个", "共 %d 個物品，已放置 %d 個"),

        Map.entry("强制调整", "強制調整"),
        Map.entry("强制使用设置中的数值，忽略配置文件。",
            "強制使用設定中的縮放與播放速度，忽略實體設定的數值"),
        Map.entry("显示副标题", "顯示副標題"),
        Map.entry("在管理窗口品牌区显示副标题", "在管理視窗品牌區顯示副標題"),
        Map.entry("副标题", "副標題"),
        Map.entry("自定义管理窗口的副标题",
            "管理視窗品牌區顯示的副標題，留空時使用預設文字"),
        Map.entry("自定义样式", "自訂樣式"),
        Map.entry("编写css文本来改变窗口外观",
            "填寫自訂 CSS 文字，用於改變視窗外觀；留空則不使用"),

        Map.entry("语言", "語言"),
        Map.entry("切换系统语言，立即生效。", "切換系統語言，立即生效。"),
        Map.entry("实体大小", "實體大小"),
        Map.entry("整数缩放实体大小", "整數縮放實體大小"),
        Map.entry("影响实体动画播放速度", "影響實體動畫播放速度"),
        Map.entry("实体始终在顶部显示", "實體始終在頂部顯示"),
        Map.entry("强制使用设置中的数值", "強制使用設定中的數值"),
        Map.entry("启用调试窗口", "啟用偵錯視窗"),
        Map.entry("管理窗口显示副标题", "管理視窗顯示副標題"),
        Map.entry("副标题内容", "副標題內容"),
        Map.entry("你可以修改游戏标志下方的副标题", "你可以修改遊戲標誌下方的副標題"),
        Map.entry("修改界面外观", "修改介面外觀"),

        Map.entry("隐藏副标题", "隱藏副標題"),
        Map.entry("隐藏标志下方的副标题", "隱藏標誌下方的副標題"),
        Map.entry("可以修改标志下方的副标题", "可以修改標誌下方的副標題")
    );

    // 当前生效的语言代码，默认简体中文
    private static String current = ZH_HANS;

    /**
     * 创建实例
     * 私有构造方法，该类型只提供静态方法
     */
    private Lang() {
    }

    /**
     * 切换语言
     * 传入值会先被规范化
     */
    static void set(String language) {
        current = normalize(language);
    }

    /**
     * 读取当前语言
     * 返回当前语言代码
     */
    static String current() {
        return current;
    }

    /**
     * 判断英文
     * 当前语言是否为英文
     */
    static boolean isEnglish() {
        return EN.equals(current);
    }

    /**
     * 判断繁体中文
     * 当前语言是否为繁体中文
     */
    static boolean isTraditional() {
        return ZH_HANT.equals(current);
    }

    /**
     * 取成对文案
     * 返回与当前语言匹配的一条
     */
    static String t(String simplified, String english) {
        return isEnglish() ? english : zh(simplified);
    }

    /**
     * 转为繁体文案
     * 按当前语言把简体文案转换为繁体，未收录的条目原样返回
     */
    static String zh(String simplified) {
        return isTraditional() ? TRADITIONAL.getOrDefault(simplified, simplified) : simplified;
    }

    /**
     * 规范化语言代码
     * 把任意语言标签归一化为受支持的三种代码之一，无法识别时回退简体中文
     */
    static String normalize(String language) {
        if (language == null) {
            return ZH_HANS;
        }
        String value = language.trim().toLowerCase(Locale.ROOT);
        if (value.startsWith("en")) {
            return EN;
        }
        if (value.equals("zh-hant") || value.equals("zh-tw") || value.equals("zh-hk")
            || value.equals("zh-mo")) {
            return ZH_HANT;
        }
        return ZH_HANS;
    }
}
