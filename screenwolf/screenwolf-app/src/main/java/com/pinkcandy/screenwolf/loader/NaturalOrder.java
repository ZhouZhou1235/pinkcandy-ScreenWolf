package com.pinkcandy.screenwolf.loader;

import java.util.Comparator;

/**
 * 自然排序：让 {@code frame_2} 排在 {@code frame_10} 前面。
 */
final class NaturalOrder implements Comparator<String> {
    static final NaturalOrder INSTANCE = new NaturalOrder();

    private NaturalOrder() {
    }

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

    private static String stripLeadingZeros(String number) {
        int index = 0;
        while (index < number.length() - 1 && number.charAt(index) == '0') {
            index++;
        }
        return number.substring(index);
    }
}
