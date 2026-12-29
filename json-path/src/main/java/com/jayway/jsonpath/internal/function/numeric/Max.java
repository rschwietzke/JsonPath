package com.jayway.jsonpath.internal.function.numeric;

/**
 * Defines the summation of a series of JSONArray numerical values
 *
 * Created by mattg on 6/26/15.
 */
public class Max extends AbstractAggregation {
    private double max = Double.MIN_VALUE;

    @Override
    protected void next(Number value) {
        double v = value.doubleValue();
        if (max < v) {
            max = v;
        }
    }

    @Override
    protected Number getValue() {
        return max;
    }
}
