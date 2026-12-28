package com.jayway.jsonpath.internal.function.numeric;

/**
 * Provides the standard deviation of a series of numbers
 *
 * Created by mattg on 6/27/15.
 */
public class StandardDeviation extends AbstractAggregation {
    private double sumSq = 0d;
    private double sum = 0d;
    private long count = 0L;

    @Override
    protected void next(Number value) {
        double v = value.doubleValue();
        sum += v;
        sumSq += v * v;
        count++;
    }

    @Override
    protected Number getValue() {
        double c = count;
        return Math.sqrt(sumSq / c - sum * sum / c / c);
    }
}
