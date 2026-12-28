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

import com.jayway.jsonpath.Option;
import com.jayway.jsonpath.internal.PathRef;
import com.jayway.jsonpath.spi.json.AbstractJsonProvider;
import com.jayway.jsonpath.spi.json.JsonProvider;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;

/**
 *
 */
public class ScanPathToken extends PathToken {

    ScanPathToken() {
    }

    @Override
    public void evaluate(String currentPath, PathRef parent, Object model, EvaluationContextImpl ctx) {
        PathToken pt = next();

        // Ultra-fast specialized deep scan for the most common read case: $..singleProperty (e.g., $..price, $..author)
        if (!ctx.computePaths() && !ctx.forUpdate()
                && pt instanceof PropertyPathToken ppt
                && ppt.singlePropertyCase()
                && ppt.isLeaf()) {
            boolean defaultLeafNull = ctx.containsOption(Option.DEFAULT_PATH_LEAF_TO_NULL);
            JsonProvider jp = ctx.jsonProvider();
            boolean rawCollections = jp instanceof AbstractJsonProvider ajp && ajp.usesRawCollections();
            if (rawCollections) {
                walkSinglePropertyLeafRaw(ppt.getSingleProperty(), defaultLeafNull, model, ctx);
            } else {
                walkSinglePropertyLeafProvider(ppt.getSingleProperty(), defaultLeafNull, model, ctx, jp);
            }
            return;
        }

        walk(pt, currentPath, parent, model, ctx, createScanPredicate(pt, ctx));
    }

    @SuppressWarnings("unchecked")
    private static void walkSinglePropertyLeafRaw(String property, boolean defaultLeafNull, Object model, EvaluationContextImpl ctx) {
        if (model instanceof Map<?, ?> map) {
            Object val = ((Map<Object, Object>) map).getOrDefault(property, JsonProvider.UNDEFINED);
            if (val != JsonProvider.UNDEFINED) {
                ctx.addResult(null, PathRef.NO_OP, val);
            } else if (defaultLeafNull) {
                ctx.addResult(null, PathRef.NO_OP, null);
            }
            for (Object child : map.values()) {
                if (child instanceof Map || child instanceof List) {
                    walkSinglePropertyLeafRaw(property, defaultLeafNull, child, ctx);
                }
            }
        } else if (model instanceof List<?> list) {
            if (list instanceof RandomAccess) {
                for (int i = 0, n = list.size(); i < n; i++) {
                    Object child = list.get(i);
                    if (child instanceof Map || child instanceof List) {
                        walkSinglePropertyLeafRaw(property, defaultLeafNull, child, ctx);
                    }
                }
            } else {
                for (Object child : list) {
                    if (child instanceof Map || child instanceof List) {
                        walkSinglePropertyLeafRaw(property, defaultLeafNull, child, ctx);
                    }
                }
            }
        }
    }

    private static void walkSinglePropertyLeafProvider(String property, boolean defaultLeafNull, Object model, EvaluationContextImpl ctx, JsonProvider jp) {
        if (jp.isMap(model)) {
            Object val = jp.getMapValue(model, property);
            if (val != JsonProvider.UNDEFINED) {
                ctx.addResult(null, PathRef.NO_OP, val);
            } else if (defaultLeafNull) {
                ctx.addResult(null, PathRef.NO_OP, null);
            }
            for (String key : jp.getPropertyKeys(model)) {
                Object child = jp.getMapValue(model, key);
                if (child != JsonProvider.UNDEFINED && (jp.isMap(child) || jp.isArray(child))) {
                    walkSinglePropertyLeafProvider(property, defaultLeafNull, child, ctx, jp);
                }
            }
        } else if (jp.isArray(model)) {
            int len = jp.length(model);
            for (int i = 0; i < len; i++) {
                Object child = jp.getArrayIndex(model, i);
                if (jp.isMap(child) || jp.isArray(child)) {
                    walkSinglePropertyLeafProvider(property, defaultLeafNull, child, ctx, jp);
                }
            }
        }
    }

    public static void walk(PathToken pt, String currentPath, PathRef parent, Object model, EvaluationContextImpl ctx, Predicate predicate) {
        JsonProvider jp = ctx.jsonProvider();
        if (jp.isMap(model)) {
            walkObject(pt, currentPath, parent, model, ctx, predicate);
        } else if (jp.isArray(model)) {
            walkArray(pt, currentPath, parent, model, ctx, predicate);
        }
    }

    public static void walkArray(PathToken pt, String currentPath, PathRef parent, Object model, EvaluationContextImpl ctx, Predicate predicate) {
        JsonProvider jp = ctx.jsonProvider();
        boolean computePaths = ctx.computePaths();
        boolean forUpdate = ctx.forUpdate();
        boolean rawCollections = jp instanceof AbstractJsonProvider ajp && ajp.usesRawCollections();

        if (predicate.matches(model)) {
            if (pt.isLeaf()) {
                pt.evaluate(currentPath, parent, model, ctx);
            } else {
                PathToken next = pt.next();
                int prevUpstreamIdx = ctx.upstreamArrayIndex();
                PathToken prevUpstreamTarget = ctx.upstreamArrayTarget();
                try {
                    Iterable<?> models = jp.toIterable(model);
                    int idx = 0;
                    for (Object evalModel : models) {
                        String evalPath = computePaths ? currentPath + "[" + idx + "]" : null;
                        ctx.setUpstreamArrayIndex(idx, next);
                        next.evaluate(evalPath, parent, evalModel, ctx);
                        idx++;
                    }
                } finally {
                    ctx.setUpstreamArrayIndex(prevUpstreamIdx, prevUpstreamTarget);
                }
            }
        }

        if (rawCollections && !computePaths && !forUpdate && model instanceof List<?> list && list instanceof RandomAccess) {
            for (int i = 0, n = list.size(); i < n; i++) {
                Object evalModel = list.get(i);
                if (evalModel instanceof Map || evalModel instanceof List) {
                    walk(pt, null, PathRef.NO_OP, evalModel, ctx, predicate);
                }
            }
            return;
        }

        Iterable<?> models = jp.toIterable(model);
        int idx = 0;
        for (Object evalModel : models) {
            if (jp.isMap(evalModel) || jp.isArray(evalModel)) {
                String evalPath = computePaths ? currentPath + "[" + idx + "]" : null;
                PathRef ref = forUpdate ? PathRef.create(model, idx) : PathRef.NO_OP;
                walk(pt, evalPath, ref, evalModel, ctx, predicate);
            }
            idx++;
        }
    }

    public static void walkObject(PathToken pt, String currentPath, PathRef parent, Object model, EvaluationContextImpl ctx, Predicate predicate) {
        if (predicate.matches(model)) {
            pt.evaluate(currentPath, parent, model, ctx);
        }

        JsonProvider jp = ctx.jsonProvider();
        boolean computePaths = ctx.computePaths();
        boolean forUpdate = ctx.forUpdate();
        boolean rawCollections = jp instanceof AbstractJsonProvider ajp && ajp.usesRawCollections();

        if (rawCollections && !computePaths && !forUpdate && model instanceof Map<?, ?> map) {
            for (Object child : map.values()) {
                if (child instanceof Map || child instanceof List) {
                    walk(pt, null, PathRef.NO_OP, child, ctx, predicate);
                }
            }
            return;
        }

        Collection<String> properties = jp.getPropertyKeys(model);
        for (String property : properties) {
            Object propertyModel = jp.getMapValue(model, property);
            if (propertyModel != JsonProvider.UNDEFINED && (jp.isMap(propertyModel) || jp.isArray(propertyModel))) {
                String evalPath = computePaths ? currentPath + "['" + property + "']" : null;
                PathRef ref = forUpdate ? PathRef.create(model, property) : PathRef.NO_OP;
                walk(pt, evalPath, ref, propertyModel, ctx, predicate);
            }
        }
    }

    private static Predicate createScanPredicate(final PathToken target, final EvaluationContextImpl ctx) {
        if (target instanceof PropertyPathToken ppt) {
            return new PropertyPathTokenPredicate(ppt, ctx);
        } else if (target instanceof ArrayPathToken) {
            return new ArrayPathTokenPredicate(ctx);
        } else if (target instanceof WildcardPathToken) {
            return WILD_PREDICATE;
        } else if (target instanceof PredicatePathToken predToken) {
            return new FilterPathTokenPredicate(predToken, ctx);
        } else {
            return FALSE_PREDICATE;
        }
    }

    @Override
    public boolean isTokenDefinite() {
        return false;
    }

    @Override
    public String getPathFragment() {
        return "..";
    }

    @Override
    PathToken copySingleToken() {
        return new ScanPathToken();
    }

    private interface Predicate {
        boolean matches(Object model);
    }

    private static final Predicate FALSE_PREDICATE = model -> false;
    private static final Predicate WILD_PREDICATE = model -> true;

    private static final class FilterPathTokenPredicate implements Predicate {
        private final EvaluationContextImpl ctx;
        private final PredicatePathToken predicatePathToken;

        private FilterPathTokenPredicate(PredicatePathToken target, EvaluationContextImpl ctx) {
            this.ctx = ctx;
            this.predicatePathToken = target;
        }

        @Override
        public boolean matches(Object model) {
            return predicatePathToken.accept(model, ctx.rootDocument(), ctx.configuration(), ctx);
        }
    }

    private static final class ArrayPathTokenPredicate implements Predicate {
        private final JsonProvider jsonProvider;

        private ArrayPathTokenPredicate(EvaluationContextImpl ctx) {
            this.jsonProvider = ctx.jsonProvider();
        }

        @Override
        public boolean matches(Object model) {
            return jsonProvider.isArray(model);
        }
    }

    private static final class PropertyPathTokenPredicate implements Predicate {
        private final EvaluationContextImpl ctx;
        private final JsonProvider jsonProvider;
        private final PropertyPathToken propertyPathToken;
        private final String singleProperty;
        private final boolean alwaysMatch;

        private PropertyPathTokenPredicate(PropertyPathToken target, EvaluationContextImpl ctx) {
            this.ctx = ctx;
            this.jsonProvider = ctx.jsonProvider();
            this.propertyPathToken = target;
            this.singleProperty = target.getSingleProperty();
            this.alwaysMatch = !target.isTokenDefinite()
                    || (target.isLeaf() && ctx.containsOption(Option.DEFAULT_PATH_LEAF_TO_NULL));
        }

        @Override
        public boolean matches(Object model) {
            if (!jsonProvider.isMap(model)) {
                return false;
            }
            if (alwaysMatch) {
                return true;
            }
            if (singleProperty != null) {
                return jsonProvider.getMapValue(model, singleProperty) != JsonProvider.UNDEFINED;
            }
            Collection<String> keys = jsonProvider.getPropertyKeys(model);
            return keys.containsAll(propertyPathToken.getProperties());
        }
    }
}
