package com.jayway.jsonpath.internal.function.numeric;

/**
 * Defines the summation of a series of JSONArray numerical values
 *
 * Created by mattg on 6/26/15.
 */
public class Min extends AbstractAggregation {
    private double min = Double.MAX_VALUE;

    @Override
    protected void next(Number value) {
        double v = value.doubleValue();
        if (min > v) {
            min = v;
        }
    }

    @Override
    protected Number getValue() {
        return min;
    }
}
