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

import com.jayway.jsonpath.InvalidPathException;
import com.jayway.jsonpath.Option;
import com.jayway.jsonpath.PathNotFoundException;
import com.jayway.jsonpath.internal.PathRef;
import com.jayway.jsonpath.internal.Utils;

import java.util.List;

import static com.jayway.jsonpath.internal.Utils.onlyOneIsTrueNonThrow;

/**
 *
 */
public class PropertyPathToken extends PathToken {

    private final List<String> properties;
    private final String singleProperty;
    private final String stringDelimiter;
    private String pathFragment;

    public PropertyPathToken(List<String> properties, char stringDelimiter) {
        if (properties.isEmpty()) {
            throw new InvalidPathException("Empty properties");
        }
        this.properties = properties;
        this.singleProperty = properties.size() == 1 ? properties.get(0) : null;
        this.stringDelimiter = stringDelimiter == '\'' ? "'" : (stringDelimiter == '"' ? "\"" : Character.toString(stringDelimiter));
    }

    public List<String> getProperties() {
        return properties;
    }

    String getSingleProperty() {
        return singleProperty;
    }

    public boolean singlePropertyCase() {
        return singleProperty != null;
    }

    public boolean multiPropertyMergeCase() {
        return isLeaf() && singleProperty == null;
    }

    public boolean multiPropertyIterationCase() {
        // Semantics of this case is the same as semantics of ArrayPathToken with INDEX_SEQUENCE operation.
        return !isLeaf() && singleProperty == null;
    }

    @Override
    public void evaluate(String currentPath, PathRef parent, Object model, EvaluationContextImpl ctx) {
        // Can't assert it in ctor because isLeaf() could be changed later on.
        assert onlyOneIsTrueNonThrow(singlePropertyCase(), multiPropertyMergeCase(), multiPropertyIterationCase());

        if (!ctx.jsonProvider().isMap(model)) {
            if (!isUpstreamDefinite()
                    || ctx.containsOption(Option.SUPPRESS_EXCEPTIONS)) {
                return;
            } else {
                String m = model == null ? "null" : model.getClass().getName();
                throw new PathNotFoundException(String.format(
                        "Expected to find an object with property %s in path %s but found '%s'. " +
                                "This is not a json object according to the JsonProvider: '%s'.",
                        getPathFragment(), resolveUpstreamPath(currentPath, ctx), m, ctx.configuration().jsonProvider().getClass().getName()));
            }
        }

        if (singleProperty != null) {
            handleSingleProperty(currentPath, model, ctx, singleProperty);
            return;
        }
        if (isLeaf()) {
            handleObjectProperty(currentPath, model, ctx, properties);
            return;
        }

        assert multiPropertyIterationCase();
        for (int i = 0, size = properties.size(); i < size; i++) {
            handleSingleProperty(currentPath, model, ctx, properties.get(i));
        }
    }

    @Override
    public boolean isTokenDefinite() {
        // in case of leaf multiprops will be merged, so it's kinda definite
        return singleProperty != null || isLeaf();
    }

    @Override
    public String getPathFragment() {
        String frag = pathFragment;
        if (frag == null) {
            if (singleProperty != null) {
                frag = "[" + stringDelimiter + singleProperty + stringDelimiter + "]";
            } else {
                frag = "[" + Utils.join(",", stringDelimiter, properties) + "]";
            }
            pathFragment = frag;
        }
        return frag;
    }

    @Override
    PathToken copySingleToken() {
        return new PropertyPathToken(properties, stringDelimiter.charAt(0));
    }
}
