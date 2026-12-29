package com.jayway.jsonpath.internal.path;

import com.jayway.jsonpath.internal.PathRef;
import com.jayway.jsonpath.internal.function.Parameter;
import com.jayway.jsonpath.internal.function.PathFunction;
import com.jayway.jsonpath.internal.function.PathFunctionFactory;
import com.jayway.jsonpath.internal.function.latebinding.JsonLateBindingValue;
import com.jayway.jsonpath.internal.function.latebinding.PathLateBindingValue;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Token representing a Function call to one of the functions produced via the FunctionFactory
 *
 * @see PathFunctionFactory
 *
 * Created by mattg on 6/27/15.
 */
public class FunctionPathToken extends PathToken {

    private final String functionName;
    private final String pathFragment;
    private List<Parameter> functionParams;

    public FunctionPathToken(String pathFragment, List<Parameter> parameters) {
        this.pathFragment = pathFragment + ((parameters != null && parameters.size() > 0) ? "(...)" : "()");
        if(null != pathFragment){
            functionName = pathFragment;
            functionParams = parameters;
        } else {
            functionName = null;
            functionParams = null;
        }
    }

    @Override
    public void evaluate(String currentPath, PathRef parent, Object model, EvaluationContextImpl ctx) {
        PathFunction pathFunction = PathFunctionFactory.newFunction(functionName);
        List<Parameter> boundParams = bindParameters(ctx);
        Object result = pathFunction.invoke(currentPath, parent, model, ctx, boundParams);
        String evalPath = ctx.computePaths() ? currentPath + "." + functionName : null;
        ctx.addResult(evalPath, parent, result);
        if (!isLeaf()) {
            next().evaluate(currentPath, parent, result, ctx);
        }
    }

    private List<Parameter> bindParameters(EvaluationContextImpl ctx) {
        List<Parameter> params = this.functionParams;
        if (params == null || params.isEmpty()) {
            return params;
        }
        int size = params.size();
        if (size == 1) {
            return Collections.singletonList(bindSingleParameter(params.get(0), ctx));
        }
        List<Parameter> bound = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            bound.add(bindSingleParameter(params.get(i), ctx));
        }
        return bound;
    }

    private static Parameter bindSingleParameter(Parameter template, EvaluationContextImpl ctx) {
        return switch (template.getType()) {
            case PATH -> {
                Parameter copy = new Parameter(template.getPath());
                copy.setLateBinding(new PathLateBindingValue(template.getPath(), ctx.rootDocument(), ctx.configuration()));
                copy.setEvaluated(true);
                yield copy;
            }
            case JSON -> {
                Parameter copy = new Parameter(template.getJson());
                copy.setLateBinding(new JsonLateBindingValue(ctx.configuration().jsonProvider(), template));
                copy.setEvaluated(true);
                yield copy;
            }
        };
    }

    /**
     * Return the actual value by indicating true. If this return was false then we'd return the value in an array which
     * isn't what is desired - true indicates the raw value is returned.
     *
     * @return true if token is definite
     */
    @Override
    public boolean isTokenDefinite() {
        return true;
    }

    @Override
    public String getPathFragment() {
        return "." + pathFragment;
    }


    public void setParameters(List<Parameter> parameters) {
        this.functionParams = parameters;
    }

    public List<Parameter> getParameters() {
        return this.functionParams;
    }

    public String getFunctionName() {
        return this.functionName;
    }

    @Override
    PathToken copySingleToken() {
        return new FunctionPathToken(functionName, functionParams);
    }
}
