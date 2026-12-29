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
import com.jayway.jsonpath.PathNotFoundException;
import com.jayway.jsonpath.internal.PathRef;
import com.jayway.jsonpath.spi.json.AbstractJsonProvider;
import com.jayway.jsonpath.spi.json.JsonProvider;

import java.util.List;
import java.util.Map;
import java.util.RandomAccess;

/**
 *
 */
public class WildcardPathToken extends PathToken {

    public WildcardPathToken() {
    }

    @Override
    public void evaluate(String currentPath, PathRef parent, Object model, EvaluationContextImpl ctx) {
        JsonProvider jp = ctx.jsonProvider();
        boolean rawCollections = jp instanceof AbstractJsonProvider ajp && ajp.usesRawCollections();
        if (jp.isMap(model)) {
            if (rawCollections && !ctx.computePaths() && !ctx.forUpdate() && model instanceof Map<?, ?> map) {
                if (isLeaf()) {
                    if (!shouldEmitLeafResult(ctx)) {
                        return;
                    }
                    ctx.ensureResultCapacity(map.size(), true);
                    for (Object val : map.values()) {
                        ctx.addResult(null, PathRef.NO_OP, val);
                    }
                } else {
                    PathToken nextToken = next();
                    if (nextToken.isPathDefinite()) {
                        ctx.ensureResultCapacity(map.size(), false);
                    }
                    for (Object val : map.values()) {
                        nextToken.evaluate(null, PathRef.NO_OP, val, ctx);
                    }
                }
                return;
            }
            for (String property : jp.getPropertyKeys(model)) {
                handleSingleProperty(currentPath, model, ctx, property);
            }
        } else if (jp.isArray(model)) {
            boolean requireProps = ctx.containsOption(Option.REQUIRE_PROPERTIES);
            if (rawCollections && !ctx.computePaths() && !ctx.forUpdate() && model instanceof List<?> list && list instanceof RandomAccess) {
                int len = list.size();
                if (isLeaf()) {
                    ctx.ensureResultCapacity(len, true);
                    for (int idx = 0; idx < len; idx++) {
                        ctx.addResult(null, PathRef.NO_OP, list.get(idx));
                    }
                } else {
                    PathToken nextToken = next();
                    if (nextToken.isPathDefinite()) {
                        ctx.ensureResultCapacity(len, false);
                    }
                    for (int idx = 0; idx < len; idx++) {
                        try {
                            nextToken.evaluate(null, PathRef.NO_OP, list.get(idx), ctx);
                        } catch (PathNotFoundException p) {
                            if (requireProps) {
                                throw p;
                            }
                        }
                    }
                }
                return;
            }
            int len = jp.length(model);
            if (isLeaf()) {
                ctx.ensureResultCapacity(len, true);
            } else if (next().isPathDefinite()) {
                ctx.ensureResultCapacity(len, false);
            }
            for (int idx = 0; idx < len; idx++) {
                try {
                    handleArrayElement(idx, jp.getArrayIndex(model, idx), currentPath, model, ctx);
                } catch (PathNotFoundException p){
                    if (requireProps) {
                        throw p;
                    }
                }
            }
        }
    }


    @Override
    public boolean isTokenDefinite() {
        return false;
    }

    @Override
    public String getPathFragment() {
        return "[*]";
    }

    @Override
    PathToken copySingleToken() {
        return new WildcardPathToken();
    }
}
