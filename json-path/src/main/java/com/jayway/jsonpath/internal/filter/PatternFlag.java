package com.jayway.jsonpath.internal.filter;

import java.util.regex.Pattern;

public enum PatternFlag {
    UNIX_LINES(Pattern.UNIX_LINES, 'd'),
    CASE_INSENSITIVE(Pattern.CASE_INSENSITIVE, 'i'),
    COMMENTS(Pattern.COMMENTS, 'x'),
    MULTILINE(Pattern.MULTILINE, 'm'),
    DOTALL(Pattern.DOTALL, 's'),
    UNICODE_CASE(Pattern.UNICODE_CASE, 'u'),
    UNICODE_CHARACTER_CLASS(Pattern.UNICODE_CHARACTER_CLASS, 'U');

    private final int code;
    private final char flag;

    private PatternFlag(int code, char flag) {
        this.code = code;
        this.flag = flag;
    }

    public static int parseFlags(char[] flags) {
        int flagsValue = 0;
        for (char flag : flags) {
            flagsValue |= getCodeByFlag(flag);
        }
        return flagsValue;
    }

    public static String parseFlags(int flags) {
        if (flags == 0) {
            return "";
        }
        StringBuilder builder = new StringBuilder(7);
        for (PatternFlag patternFlag : PatternFlag.values()) {
            if ((patternFlag.code & flags) == patternFlag.code) {
                builder.append(patternFlag.flag);
            }
        }
        return builder.toString();
    }

    static int getCodeByFlag(char flag) {
        return switch (flag) {
            case 'd' -> Pattern.UNIX_LINES;
            case 'i' -> Pattern.CASE_INSENSITIVE;
            case 'x' -> Pattern.COMMENTS;
            case 'm' -> Pattern.MULTILINE;
            case 's' -> Pattern.DOTALL;
            case 'u' -> Pattern.UNICODE_CASE;
            case 'U' -> Pattern.UNICODE_CHARACTER_CLASS;
            default -> 0;
        };
    }
}
