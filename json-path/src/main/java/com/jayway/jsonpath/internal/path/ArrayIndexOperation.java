package com.jayway.jsonpath.internal.path;

import com.jayway.jsonpath.InvalidPathException;
import com.jayway.jsonpath.internal.Utils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static java.lang.Character.isDigit;

public class ArrayIndexOperation {

    private final List<Integer> indexes;
    private final int[] indexArray;
    private String cachedString;

    private ArrayIndexOperation(List<Integer> indexes, int[] indexArray) {
        this.indexes = Collections.unmodifiableList(indexes);
        this.indexArray = indexArray;
    }

    public List<Integer> indexes() {
        return indexes;
    }

    int[] indexArray() {
        return indexArray;
    }

    int singleIndex() {
        return indexArray[0];
    }

    public boolean isSingleIndexOperation(){
        return indexArray.length == 1;
    }

    @Override
    public String toString() {
        String s = cachedString;
        if (s == null) {
            if (indexArray.length == 1) {
                s = "[" + indexArray[0] + "]";
            } else {
                s = "[" + Utils.join(",", indexes) + "]";
            }
            cachedString = s;
        }
        return s;
    }

    public static ArrayIndexOperation parse(String operation) {
        int len = operation.length();
        // Fast path: single integer without comma
        int commaCount = 0;
        for (int i = 0; i < len; i++) {
            char c = operation.charAt(i);
            if (c == ',') {
                commaCount++;
            } else if (!isDigit(c) && c != ' ' && c != '-') {
                throw new InvalidPathException("Failed to parse ArrayIndexOperation: " + operation);
            }
        }

        if (commaCount == 0) {
            int val = parseInteger(operation, 0, len);
            int[] arr = new int[]{val};
            return new ArrayIndexOperation(Collections.singletonList(val), arr);
        }

        int count = commaCount + 1;
        int[] arr = new int[count];
        List<Integer> tempIndexes = new ArrayList<>(count);
        int start = 0;
        int idx = 0;
        for (int i = 0; i <= len; i++) {
            if (i == len || operation.charAt(i) == ',') {
                int val = parseInteger(operation, start, i);
                arr[idx++] = val;
                tempIndexes.add(val);
                start = i + 1;
            }
        }

        return new ArrayIndexOperation(tempIndexes, arr);
    }

    private static int parseInteger(String str, int start, int end) {
        while (start < end && str.charAt(start) == ' ') {
            start++;
        }
        while (end > start && str.charAt(end - 1) == ' ') {
            end--;
        }
        try {
            return Integer.parseInt(str, start, end, 10);
        } catch (Exception e){
            throw new InvalidPathException("Failed to parse token in ArrayIndexOperation: " + str.substring(start, end), e);
        }
    }
}
