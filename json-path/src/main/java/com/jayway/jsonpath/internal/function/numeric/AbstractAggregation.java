package com.jayway.jsonpath.internal.function.numeric;

import com.jayway.jsonpath.JsonPathException;
import com.jayway.jsonpath.internal.EvaluationContext;
import com.jayway.jsonpath.internal.PathRef;
import com.jayway.jsonpath.internal.function.Parameter;
import com.jayway.jsonpath.internal.function.PathFunction;
import com.jayway.jsonpath.spi.json.AbstractJsonProvider;
import com.jayway.jsonpath.spi.json.JsonProvider;

import java.util.List;
import java.util.RandomAccess;

/**
 * Defines the pattern for processing numerical values via an abstract implementation that iterates over the collection
 * of JSONArray entities and verifies that each is a numerical value and then passes that along the abstract methods
 *
 *
 * Created by mattg on 6/26/15.
 */
public abstract class AbstractAggregation implements PathFunction {

    /**
     * Defines the next value in the array to the mathmatical function
     *
     * @param value
     *      The numerical value to process next
     */
    protected abstract void next(Number value);

    /**
     * Obtains the value generated via the series of next value calls
     *
     * @return
     *      A numerical answer based on the input value provided
     */
    protected abstract Number getValue();

    @Override
    public Object invoke(String currentPath, PathRef parent, Object model, EvaluationContext ctx, List<Parameter> parameters) {
        int count = 0;
        JsonProvider jp = ctx.configuration().jsonProvider();
        boolean rawCollections = jp instanceof AbstractJsonProvider ajp && ajp.usesRawCollections();
        if (jp.isArray(model)) {
            if (rawCollections && model instanceof List<?> list && list instanceof RandomAccess) {
                for (int i = 0, size = list.size(); i < size; i++) {
                    Object obj = list.get(i);
                    if (obj instanceof Number value) {
                        count++;
                        next(value);
                    }
                }
            } else {
                Iterable<?> objects = jp.toIterable(model);
                for (Object obj : objects) {
                    if (obj instanceof Number value) {
                        count++;
                        next(value);
                    }
                }
            }
        }
        if (parameters != null) {
            for (int p = 0, pSize = parameters.size(); p < pSize; p++) {
                Object paramVal = parameters.get(p).getValue();
                if (jp.isArray(paramVal)) {
                    if (rawCollections && paramVal instanceof List<?> list && list instanceof RandomAccess) {
                        for (int i = 0, size = list.size(); i < size; i++) {
                            Object o = list.get(i);
                            if (o instanceof Number value) {
                                count++;
                                next(value);
                            }
                        }
                    } else {
                        for (Object o : jp.toIterable(paramVal)) {
                            if (o instanceof Number value) {
                                count++;
                                next(value);
                            }
                        }
                    }
                } else if (paramVal instanceof Number value) {
                    count++;
                    next(value);
                }
            }
        }
        if (count != 0) {
            return getValue();
        }
        throw new JsonPathException("Aggregation function attempted to calculate value using empty array");
    }
}
