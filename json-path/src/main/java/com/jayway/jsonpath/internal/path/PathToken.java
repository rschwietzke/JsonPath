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
import com.jayway.jsonpath.internal.Utils;
import com.jayway.jsonpath.internal.function.PathFunction;
import com.jayway.jsonpath.spi.json.JsonProvider;

import java.util.List;

public abstract class PathToken {

    private PathToken prev;
    private PathToken next;
    // -1 = unset, 0 = false, 1 = true
    private byte definite = -1;
    private byte upstreamDefinite = -1;
    private int upstreamArrayIndex = -1;


    public void setUpstreamArrayIndex(int idx){
        upstreamArrayIndex = idx;
    }

    PathToken appendTailToken(PathToken next) {
        this.next = next;
        this.next.prev = this;
        return next;
    }

    void handleSingleProperty(String currentPath, Object model, EvaluationContextImpl ctx, String property) {
        boolean computePaths = ctx.computePaths();
        String evalPath = computePaths ? currentPath + "['" + property + "']" : null;
        Object propertyVal = ctx.jsonProvider().getMapValue(model, property);
        if (propertyVal == JsonProvider.UNDEFINED) {
            assert this instanceof PropertyPathToken : "only PropertyPathToken is supported";

            if (isLeaf()) {
                if (ctx.containsOption(Option.DEFAULT_PATH_LEAF_TO_NULL)) {
                    propertyVal = null;
                } else {
                    if (ctx.containsOption(Option.SUPPRESS_EXCEPTIONS) ||
                       !ctx.containsOption(Option.REQUIRE_PROPERTIES)) {
                        return;
                    } else {
                        String msgPath = evalPath != null ? evalPath : resolveUpstreamPath(currentPath, ctx) + "['" + property + "']";
                        throw new PathNotFoundException("No results for path: " + msgPath);
                    }
                }
            } else {
                if (!(isUpstreamDefinite() && isTokenDefinite()) &&
                   !ctx.containsOption(Option.REQUIRE_PROPERTIES) ||
                   ctx.containsOption(Option.SUPPRESS_EXCEPTIONS)) {
                    return;
                } else {
                    String msgPath = evalPath != null ? evalPath : resolveUpstreamPath(currentPath, ctx) + "['" + property + "']";
                    throw new PathNotFoundException("Missing property in path " + msgPath);
                }
            }
        }
        PathRef pathRef = ctx.forUpdate() ? PathRef.create(model, property) : PathRef.NO_OP;
        if (isLeaf()) {
            if (shouldEmitLeafResult(ctx)) {
                ctx.addResult(evalPath, pathRef, propertyVal);
            }
        } else {
            next.evaluate(evalPath, pathRef, propertyVal, ctx);
        }
    }

    boolean shouldEmitLeafResult(EvaluationContextImpl ctx) {
        int upIdx = (ctx.upstreamArrayTarget() == this) ? ctx.upstreamArrayIndex() : upstreamArrayIndex;
        return upIdx == -1 || matchesUpstreamArrayIndex(upIdx);
    }

    String resolveUpstreamPath(String currentPath, EvaluationContextImpl ctx) {
        if (ctx.computePaths() && currentPath != null) {
            return currentPath;
        }
        if (isUpstreamDefinite()) {
            return buildDefiniteUpstreamPath();
        }
        return currentPath != null ? currentPath : "";
    }

    private String buildDefiniteUpstreamPath() {
        PathToken p = prev();
        if (p == null) {
            return "";
        }
        if (p instanceof RootPathToken rpt) {
            return rpt.getPathFragment();
        }
        String parentPath = p.buildDefiniteUpstreamPath();
        if (p instanceof PropertyPathToken ppt && ppt.singlePropertyCase()) {
            return parentPath + "['" + ppt.getSingleProperty() + "']";
        }
        if (p instanceof ArrayIndexToken ait && ait.isSingleIndexOperation()) {
            return parentPath + "[" + ait.getSingleIndex() + "]";
        }
        if (p instanceof FunctionPathToken) {
            return parentPath;
        }
        return parentPath + p.getPathFragment();
    }

    private boolean matchesUpstreamArrayIndex(int upIdx) {
        PathToken previous = prev();
        if (previous == null) {
            return true;
        }
        return previous.getPathFragment().equals("[" + upIdx + "]");
    }

    void handleObjectProperty(String currentPath, Object model, EvaluationContextImpl ctx, List<String> properties) {
        if (properties.size() == 1) {
            handleSingleProperty(currentPath, model, ctx, properties.get(0));
            return;
        }

        boolean computePaths = ctx.computePaths();
        String evalPath = computePaths ? currentPath + "[" + Utils.join(", ", "'", properties) + "]" : null;

        assert isLeaf() : "non-leaf multi props handled elsewhere";

        JsonProvider jp = ctx.jsonProvider();
        Object merged = jp.createMap();
        boolean defaultLeafNull = ctx.containsOption(Option.DEFAULT_PATH_LEAF_TO_NULL);
        boolean requireProps = ctx.containsOption(Option.REQUIRE_PROPERTIES);
        for (int i = 0, size = properties.size(); i < size; i++) {
            String property = properties.get(i);
            Object propertyVal = jp.getMapValue(model, property);
            if (propertyVal == JsonProvider.UNDEFINED) {
                if (defaultLeafNull) {
                    propertyVal = null;
                } else if (requireProps) {
                    String msgPath = evalPath != null ? evalPath : resolveUpstreamPath(currentPath, ctx) + "[" + Utils.join(", ", "'", properties) + "]";
                    throw new PathNotFoundException("Missing property in path " + msgPath);
                } else {
                    continue;
                }
            }
            jp.setProperty(merged, property, propertyVal);
        }
        PathRef pathRef = ctx.forUpdate() ? PathRef.create(model, properties) : PathRef.NO_OP;
        ctx.addResult(evalPath, pathRef, merged);
    }

    protected void handleArrayIndex(int index, String currentPath, Object model, EvaluationContextImpl ctx) {
        JsonProvider jp = ctx.jsonProvider();
        int len = jp.length(model);
        int effectiveIndex = index < 0 ? len + index : index;
        if (effectiveIndex < 0 || effectiveIndex >= len) {
            return;
        }
        Object evalHit = jp.getArrayIndex(model, effectiveIndex);
        handleArrayElement(index, evalHit, currentPath, model, ctx);
    }

    protected void handleArrayElement(int index, Object evalHit, String currentPath, Object model, EvaluationContextImpl ctx) {
        String evalPath = ctx.computePaths() ? currentPath + "[" + index + "]" : null;
        PathRef pathRef = ctx.forUpdate() ? PathRef.create(model, index) : PathRef.NO_OP;
        if (isLeaf()) {
            ctx.addResult(evalPath, pathRef, evalHit);
        } else {
            next.evaluate(evalPath, pathRef, evalHit, ctx);
        }
    }

    PathToken prev(){
        return prev;
    }

    PathToken next() {
        if (isLeaf()) {
            throw new IllegalStateException("Current path token is a leaf");
        }
        return next;
    }

    boolean isLeaf() {
        return next == null;
    }

    boolean isRoot() {
        return prev == null;
    }

    boolean isUpstreamDefinite() {
        byte u = upstreamDefinite;
        if (u == -1) {
            boolean res = isRoot() || (prev.isTokenDefinite() && prev.isUpstreamDefinite());
            upstreamDefinite = (byte) (res ? 1 : 0);
            return res;
        }
        return u == 1;
    }

    public int getTokenCount() {
        int cnt = 1;
        PathToken token = this;

        while (!token.isLeaf()){
            token = token.next();
            cnt++;
        }
        return cnt;
    }

    public boolean isPathDefinite() {
        byte d = definite;
        if (d != -1) {
            return d == 1;
        }
        boolean isDefinite = isTokenDefinite();
        if (isDefinite && !isLeaf()) {
            isDefinite = next.isPathDefinite();
        }
        definite = (byte) (isDefinite ? 1 : 0);
        return isDefinite;
    }

    @Override
    public String toString() {
        if (isLeaf()) {
            return getPathFragment();
        } else {
            return getPathFragment() + next().toString();
        }
    }

    @Override
    public int hashCode() {
        return toString().hashCode();
    }

    @Override
    public boolean equals(Object obj) {
        return super.equals(obj);
    }

    public void invoke(PathFunction pathFunction, String currentPath, PathRef parent, Object model, EvaluationContextImpl ctx) {
        ctx.addResult(currentPath, parent, pathFunction.invoke(currentPath, parent, model, ctx, null));
    }

    public abstract void evaluate(String currentPath, PathRef parent, Object model, EvaluationContextImpl ctx);

    public abstract boolean isTokenDefinite();

    protected abstract String getPathFragment();

    public void setNext(final PathToken next) {
        this.next = next;
        this.definite = -1;
    }

    public PathToken getNext() {
        return this.next;
    }

    abstract PathToken copySingleToken();
}
