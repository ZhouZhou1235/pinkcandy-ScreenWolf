package com.pinkcandy.screenwolf.loader;

import java.util.Comparator;

/**
 * 自然顺序比较器
 *
 * 使 a2 排在 a10 之前，用于帧文件与动画名排序。
 *
 * <p>数字段先比较去前导零后的长度再比较字面值，从而体现数值大小；非数字字符按 Unicode 顺序
 * 逐个比较，前缀相同时短者在前。</p>
 */
final class NaturalOrder implements Comparator<String> {
    // 比较器无状态，全局共用一个实例
    static final NaturalOrder INSTANCE = new NaturalOrder();

    /**
     * 创建实例
     * 私有构造，只允许通过 INSTANCE 使用
     */
    private NaturalOrder() {
    }

    /**
     * 比较字符串
     * 逐字符比较，遇到数字段时按数值大小比较
     */
    @Override
    public int compare(String left, String right) {
        int i = 0;
        int j = 0;
        while (i < left.length() && j < right.length()) {
            char a = left.charAt(i);
            char b = right.charAt(j);
            if (Character.isDigit(a) && Character.isDigit(b)) {
                int startA = i;
                int startB = j;
                while (i < left.length() && Character.isDigit(left.charAt(i))) {
                    i++;
                }
                while (j < right.length() && Character.isDigit(right.charAt(j))) {
                    j++;
                }
                String numberA = stripLeadingZeros(left.substring(startA, i));
                String numberB = stripLeadingZeros(right.substring(startB, j));
                int lengthCompare = Integer.compare(numberA.length(), numberB.length());
                if (lengthCompare != 0) {
                    return lengthCompare;
                }
                int digitCompare = numberA.compareTo(numberB);
                if (digitCompare != 0) {
                    return digitCompare;
                }
            } else {
                if (a != b) {
                    return Character.compare(a, b);
                }
                i++;
                j++;
            }
        }
        return Integer.compare(left.length(), right.length());
    }

    /**
     * 去除前导零
     * 去掉数字串开头的 0，至少保留一位
     */
    private static String stripLeadingZeros(String number) {
        int index = 0;
        while (index < number.length() - 1 && number.charAt(index) == '0') {
            index++;
        }
        return number.substring(index);
    }
}
