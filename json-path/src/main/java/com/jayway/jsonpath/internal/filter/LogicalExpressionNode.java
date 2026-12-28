package com.jayway.jsonpath.internal.filter;

import com.jayway.jsonpath.internal.Utils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

public class LogicalExpressionNode extends ExpressionNode {
    protected List<ExpressionNode> chain;
    private final LogicalOperator operator;

    public static ExpressionNode createLogicalNot(ExpressionNode op) {
       return new LogicalExpressionNode(op, LogicalOperator.NOT, null);
    }

    public static LogicalExpressionNode createLogicalOr(ExpressionNode left,ExpressionNode right){
        return new LogicalExpressionNode(left, LogicalOperator.OR, right);
    }

    public static LogicalExpressionNode createLogicalOr(Collection<ExpressionNode> operands){
        return new LogicalExpressionNode(LogicalOperator.OR, operands);
    }

    public static LogicalExpressionNode createLogicalAnd(ExpressionNode left,ExpressionNode right){
        return new LogicalExpressionNode(left, LogicalOperator.AND, right);
    }

    public static LogicalExpressionNode createLogicalAnd(Collection<ExpressionNode> operands){
        return new LogicalExpressionNode(LogicalOperator.AND, operands);
    }

    private LogicalExpressionNode(ExpressionNode left, LogicalOperator operator, ExpressionNode right) {
        this.chain = new ArrayList<>(2);
        this.chain.add(left);
        this.chain.add(right);
        this.operator = operator;
    }

    private LogicalExpressionNode(LogicalOperator operator, Collection<ExpressionNode> operands) {
        this.chain = new ArrayList<>(operands);
        this.operator = operator;
    }

    public LogicalExpressionNode and(LogicalExpressionNode other){
        return createLogicalAnd(this, other);
    }

    public LogicalExpressionNode or(LogicalExpressionNode other){
        return createLogicalOr(this, other);
    }

    public LogicalOperator getOperator() {
        return operator;
    }

    public LogicalExpressionNode append(ExpressionNode expressionNode) {
        chain.add(0, expressionNode);
        return this;
    }

    @Override
    public String toString() {
        return "(" + Utils.join(" " + operator.getOperatorString() + " ", chain) + ")";
    }

    @Override
    public boolean apply(PredicateContext ctx) {
        List<ExpressionNode> ops = this.chain;
        int size = ops.size();
        if (operator == LogicalOperator.OR) {
            for (int i = 0; i < size; i++) {
                if (ops.get(i).apply(ctx)) {
                    return true;
                }
            }
            return false;
        } else if (operator == LogicalOperator.AND) {
            for (int i = 0; i < size; i++) {
                if (!ops.get(i).apply(ctx)) {
                    return false;
                }
            }
            return true;
        } else {
            return !ops.get(0).apply(ctx);
        }
    }

    @Override
    public boolean containsCustomPredicate() {
        List<ExpressionNode> ops = this.chain;
        for (int i = 0, size = ops.size(); i < size; i++) {
            ExpressionNode op = ops.get(i);
            if (op != null && op.containsCustomPredicate()) {
                return true;
            }
        }
        return false;
    }

}
