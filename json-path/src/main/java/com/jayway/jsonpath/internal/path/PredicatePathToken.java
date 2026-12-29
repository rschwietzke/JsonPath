/*
 * Copyright 2011 the original author or authors.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *       http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.jayway.jsonpath.internal.path;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.InvalidPathException;
import com.jayway.jsonpath.Predicate;
import com.jayway.jsonpath.internal.PathRef;
import com.jayway.jsonpath.internal.filter.ExpressionNode;
import com.jayway.jsonpath.internal.filter.FilterCompiler;
import com.jayway.jsonpath.spi.json.AbstractJsonProvider;
import com.jayway.jsonpath.spi.json.JsonProvider;

import java.util.Collection;
import java.util.List;
import java.util.RandomAccess;

import static java.lang.String.format;

/**
 *
 */
public class PredicatePathToken extends PathToken {

    private final Predicate[] predicates;
    private final Predicate singlePredicate;
    private final boolean allBuiltIn;

    PredicatePathToken(Predicate filter) {
        this.predicates = new Predicate[]{filter};
        this.singlePredicate = filter;
        this.allBuiltIn = isBuiltInPredicate(filter);
    }

    PredicatePathToken(Collection<Predicate> predicates) {
        Predicate[] arr = predicates.toArray(new Predicate[0]);
        this.predicates = arr;
        this.singlePredicate = arr.length == 1 ? arr[0] : null;
        boolean builtIn = true;
        for (Predicate p : arr) {
            if (!isBuiltInPredicate(p)) {
                builtIn = false;
                break;
            }
        }
        this.allBuiltIn = builtIn;
    }

    private PredicatePathToken(Predicate[] predicates, Predicate singlePredicate, boolean allBuiltIn) {
        this.predicates = predicates;
        this.singlePredicate = singlePredicate;
        this.allBuiltIn = allBuiltIn;
    }

    private static boolean isBuiltInPredicate(Predicate p) {
        return FilterCompiler.isCompiledFilter(p)
                || (p instanceof ExpressionNode en && !en.containsCustomPredicate());
    }

    boolean isAllBuiltIn() {
        return allBuiltIn;
    }

    boolean canReuseContext() {
        if (allBuiltIn) {
            return true;
        }
        Predicate single = singlePredicate;
        if (single != null) {
            return FilterCompiler.isContextReusable(single);
        }
        for (Predicate p : predicates) {
            if (!FilterCompiler.isContextReusable(p)) {
                return false;
            }
        }
        return true;
    }

    @Override
    public void evaluate(String currentPath, PathRef ref, Object model, EvaluationContextImpl ctx) {
        JsonProvider jp = ctx.jsonProvider();
        if (jp.isMap(model)) {
            if (accept(model, ctx.rootDocument(), ctx.configuration(), ctx)) {
                PathRef op = ctx.forUpdate() ? ref : PathRef.NO_OP;
                if (isLeaf()) {
                    ctx.addResult(currentPath, op, model);
                } else {
                    next().evaluate(currentPath, op, model, ctx);
                }
            }
        } else if (jp.isArray(model)) {
            Configuration config = ctx.configuration();
            Object rootDoc = ctx.rootDocument();
            boolean reuseCtx = canReuseContext();
            boolean rawCollections = jp instanceof AbstractJsonProvider ajp && ajp.usesRawCollections();
            if (rawCollections && model instanceof List<?> list && list instanceof RandomAccess) {
                int size = list.size();
                if (reuseCtx) {
                    PredicateContextImpl predCtx = new PredicateContextImpl(null, rootDoc, config, ctx);
                    for (int idx = 0; idx < size; idx++) {
                        Object idxModel = list.get(idx);
                        predCtx.setContextDocument(idxModel);
                        if (acceptWithContext(predCtx)) {
                            handleArrayElement(idx, idxModel, currentPath, model, ctx);
                        }
                    }
                } else {
                    for (int idx = 0; idx < size; idx++) {
                        Object idxModel = list.get(idx);
                        if (accept(idxModel, rootDoc, config, ctx)) {
                            handleArrayElement(idx, idxModel, currentPath, model, ctx);
                        }
                    }
                }
            } else {
                Iterable<?> objects = jp.toIterable(model);
                if (reuseCtx) {
                    PredicateContextImpl predCtx = new PredicateContextImpl(null, rootDoc, config, ctx);
                    int idx = 0;
                    for (Object idxModel : objects) {
                        predCtx.setContextDocument(idxModel);
                        if (acceptWithContext(predCtx)) {
                            handleArrayElement(idx, jp.getArrayIndex(model, idx), currentPath, model, ctx);
                        }
                        idx++;
                    }
                } else {
                    int idx = 0;
                    for (Object idxModel : objects) {
                        if (accept(idxModel, rootDoc, config, ctx)) {
                            handleArrayElement(idx, jp.getArrayIndex(model, idx), currentPath, model, ctx);
                        }
                        idx++;
                    }
                }
            }
        } else {
            if (isUpstreamDefinite()) {
                throw new InvalidPathException(format("Filter: %s can not be applied to primitives. Current context is: %s", toString(), model));
            }
        }
    }

    private boolean acceptWithContext(PredicateContextImpl ctx) {
        Predicate single = singlePredicate;
        if (single != null) {
            try {
                return single.apply(ctx);
            } catch (InvalidPathException e) {
                return false;
            }
        }
        for (Predicate predicate : predicates) {
            try {
                if (!predicate.apply(ctx)) {
                    return false;
                }
            } catch (InvalidPathException e) {
                return false;
            }
        }
        return true;
    }

    public boolean accept(final Object obj, final Object root, final Configuration configuration, EvaluationContextImpl evaluationContext) {
        PredicateContextImpl ctx = new PredicateContextImpl(obj, root, configuration, evaluationContext);
        return acceptWithContext(ctx);
    }

    @Override
    public String getPathFragment() {
        if (predicates.length == 1) {
            return "[?]";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("[");
        for (int i = 0; i < predicates.length; i++) {
            if (i != 0) {
                sb.append(",");
            }
            sb.append("?");
        }
        sb.append("]");
        return sb.toString();
    }

    @Override
    public boolean isTokenDefinite() {
        return false;
    }

    @Override
    PathToken copySingleToken() {
        return new PredicatePathToken(predicates, singlePredicate, allBuiltIn);
    }

}
