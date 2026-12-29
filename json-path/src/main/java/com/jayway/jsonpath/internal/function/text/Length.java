package com.jayway.jsonpath.internal.function.text;

import com.jayway.jsonpath.internal.EvaluationContext;
import com.jayway.jsonpath.internal.Path;
import com.jayway.jsonpath.internal.PathRef;
import com.jayway.jsonpath.internal.function.Parameter;
import com.jayway.jsonpath.internal.function.PathFunction;
import com.jayway.jsonpath.internal.path.CompiledPath;
import com.jayway.jsonpath.internal.path.EvaluationContextImpl;
import com.jayway.jsonpath.spi.json.JsonProvider;

import java.util.List;

/**
 * Provides the length of a JSONArray Object
 *
 * Created by mattg on 6/26/15.
 */
public class Length implements PathFunction {

    public static final String TOKEN_NAME = "length";

    /**
     * When we calculate the length of a path, what we're asking is given the node we land on how many children does it
     * have.  Thus when we wrote the original query what we really wanted was $..book.length() or $.length($..book.*)
     *
     * @param currentPath
     *      The current path location inclusive of the function name
     * @param parent
     *      The path location above the current function
     *
     * @param model
     *      The JSON model as input to this particular function
     *
     * @param ctx
     *      Eval context, state bag used as the path is traversed, maintains the result of executing
     *
     * @param parameters
     * @return
     */
    @Override
    public Object invoke(String currentPath, PathRef parent, Object model, EvaluationContext ctx, List<Parameter> parameters) {
        JsonProvider jp = ctx.configuration().jsonProvider();
        if (null != parameters && !parameters.isEmpty()) {

            // Use an immutable wildcard-suffixed copy of the first parameter (when it is not a function path)
            // so we request all of its children as an array without mutating the shared CompiledPath.
            Parameter lengthOfParameter = parameters.get(0);
            Path p = lengthOfParameter.getPath();
            if (p != null) {
                if (!p.isFunctionPath() && p instanceof CompiledPath cp) {
                    p = cp.withTrailingWildcard();
                }
                boolean computePaths = ctx instanceof EvaluationContextImpl eci && eci.computePaths();
                Object innerModel = (p instanceof CompiledPath cp)
                        ? cp.evaluateWithExactPathsOnError(model, model, ctx.configuration(), false, computePaths, true).getValue()
                        : p.evaluate(model, model, ctx.configuration()).getValue();
                if (jp.isArray(innerModel)) {
                    return jp.length(innerModel);
                }
            } else {
                Object val = lengthOfParameter.getValue();
                if (jp.isArray(val) || jp.isMap(val) || val instanceof String) {
                    return jp.length(val);
                }
                return null;
            }
        }
        if (jp.isArray(model)) {
            return jp.length(model);
        } else if (jp.isMap(model)) {
            return jp.length(model);
        }
        return null;
    }
}