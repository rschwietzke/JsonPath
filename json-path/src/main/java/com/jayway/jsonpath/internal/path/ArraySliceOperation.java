package com.jayway.jsonpath.internal.path;

import com.jayway.jsonpath.InvalidPathException;

import static java.lang.Character.isDigit;

public class ArraySliceOperation {

    public enum Operation {
        SLICE_FROM,
        SLICE_TO,
        SLICE_BETWEEN
    }

    private final Integer from;
    private final Integer to;
    private final int fromValue;
    private final int toValue;
    private final Operation operation;
    private String cachedString;

    private ArraySliceOperation(Integer from, Integer to, Operation operation) {
        this.from = from;
        this.to = to;
        this.fromValue = from != null ? from : 0;
        this.toValue = to != null ? to : 0;
        this.operation = operation;
    }

    public Integer from() {
        return from;
    }

    public Integer to() {
        return to;
    }

    int fromValue() {
        return fromValue;
    }

    int toValue() {
        return toValue;
    }

    public Operation operation() {
        return operation;
    }

    @Override
    public String toString() {
        String s = cachedString;
        if (s == null) {
            s = "[" + (from == null ? "" : from.toString()) + ":" + (to == null ? "" : to.toString()) + "]";
            cachedString = s;
        }
        return s;
    }

    public static ArraySliceOperation parse(String operation){
        int len = operation.length();
        int colonIdx = -1;
        for (int i = 0; i < len; i++) {
            char c = operation.charAt(i);
            if (c == ':') {
                if (colonIdx == -1) {
                    colonIdx = i;
                }
            } else if (!isDigit(c) && c != '-') {
                throw new InvalidPathException("Failed to parse SliceOperation: " + operation);
            }
        }
        if (colonIdx == -1) {
            throw new InvalidPathException("Failed to parse SliceOperation: " + operation);
        }

        int secondColon = operation.indexOf(':', colonIdx + 1);
        int toEnd = secondColon == -1 ? len : secondColon;

        Integer tempFrom = colonIdx > 0 ? Integer.parseInt(operation, 0, colonIdx, 10) : null;
        Integer tempTo = toEnd > colonIdx + 1 ? Integer.parseInt(operation, colonIdx + 1, toEnd, 10) : null;
        Operation tempOperation;

        if (tempFrom != null && tempTo == null) {
            tempOperation = Operation.SLICE_FROM;
        } else if (tempFrom != null) {
            tempOperation = Operation.SLICE_BETWEEN;
        } else if (tempTo != null) {
            tempOperation = Operation.SLICE_TO;
        } else {
            throw new InvalidPathException("Failed to parse SliceOperation: " + operation);
        }

        return new ArraySliceOperation(tempFrom, tempTo, tempOperation);
    }
}
