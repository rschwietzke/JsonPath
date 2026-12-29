package com.jayway.jsonpath.internal.function;

import com.jayway.jsonpath.InvalidPathException;
import com.jayway.jsonpath.internal.function.json.Append;
import com.jayway.jsonpath.internal.function.json.KeySetFunction;
import com.jayway.jsonpath.internal.function.numeric.Average;
import com.jayway.jsonpath.internal.function.numeric.Max;
import com.jayway.jsonpath.internal.function.numeric.Min;
import com.jayway.jsonpath.internal.function.numeric.StandardDeviation;
import com.jayway.jsonpath.internal.function.numeric.Sum;
import com.jayway.jsonpath.internal.function.sequence.First;
import com.jayway.jsonpath.internal.function.sequence.Index;
import com.jayway.jsonpath.internal.function.sequence.Last;
import com.jayway.jsonpath.internal.function.text.Concatenate;
import com.jayway.jsonpath.internal.function.text.Length;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Implements a factory that given a name of the function will return the Function implementation, or null
 * if the value is not obtained.
 *
 * Leverages the function's name in order to determine which function to execute which is maintained internally
 * here via a static map
 *
 */
public class PathFunctionFactory {

    public static final Map<String, Class> FUNCTIONS;

    // Shared stateless function singletons to avoid per-invocation allocation and reflection
    private static final PathFunction CONCAT_INSTANCE = new Concatenate();
    private static final PathFunction LENGTH_INSTANCE = new Length();
    private static final PathFunction APPEND_INSTANCE = new Append();
    private static final PathFunction KEYS_INSTANCE = new KeySetFunction();
    private static final PathFunction FIRST_INSTANCE = new First();
    private static final PathFunction LAST_INSTANCE = new Last();
    private static final PathFunction INDEX_INSTANCE = new Index();

    static {
        // New functions should be added here and ensure the name is not overridden
        Map<String, Class> map = new HashMap<>();

        // Math Functions
        map.put("avg", Average.class);
        map.put("stddev", StandardDeviation.class);
        map.put("sum", Sum.class);
        map.put("min", Min.class);
        map.put("max", Max.class);

        // Text Functions
        map.put("concat", Concatenate.class);

        // JSON Entity Functions
        map.put(Length.TOKEN_NAME, Length.class);
        map.put("size", Length.class);
        map.put("append", Append.class);
        map.put("keys", KeySetFunction.class);

        // Sequential Functions
        map.put("first", First.class);
        map.put("last", Last.class);
        map.put("index", Index.class);

        FUNCTIONS = Collections.unmodifiableMap(map);
    }

    /**
     * Returns the function by name or throws InvalidPathException if function not found.
     *
     * @see #FUNCTIONS
     * @see PathFunction
     *
     * @param name
     *      The name of the function
     *
     * @return
     *      The implementation of a function
     *
     * @throws InvalidPathException
     */
    public static PathFunction newFunction(String name) throws InvalidPathException {
        if (name == null) {
            throw new InvalidPathException("Function with name: null does not exist.");
        }
        return switch (name) {
            case "avg" -> new Average();
            case "stddev" -> new StandardDeviation();
            case "sum" -> new Sum();
            case "min" -> new Min();
            case "max" -> new Max();
            case "concat" -> CONCAT_INSTANCE;
            case Length.TOKEN_NAME, "size" -> LENGTH_INSTANCE;
            case "append" -> APPEND_INSTANCE;
            case "keys" -> KEYS_INSTANCE;
            case "first" -> FIRST_INSTANCE;
            case "last" -> LAST_INSTANCE;
            case "index" -> INDEX_INSTANCE;
            default -> createFromRegistry(name);
        };
    }

    private static PathFunction createFromRegistry(String name) {
        Class<?> functionClazz = FUNCTIONS.get(name);
        if (functionClazz == null) {
            throw new InvalidPathException("Function with name: " + name + " does not exist.");
        }
        try {
            return (PathFunction) functionClazz.getDeclaredConstructor().newInstance();
        } catch (Exception e) {
            throw new InvalidPathException("Function of name: " + name + " cannot be created", e);
        }
    }
}
