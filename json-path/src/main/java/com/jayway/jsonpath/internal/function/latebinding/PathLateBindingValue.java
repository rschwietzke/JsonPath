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
package com.jayway.jsonpath.internal.function.latebinding;

import com.jayway.jsonpath.Configuration;
import com.jayway.jsonpath.internal.Path;
import com.jayway.jsonpath.internal.path.CompiledPath;

import java.util.Objects;

/**
 * Defines the contract for late bindings, provides document state and enough context to perform the evaluation at a later
 * date such that we can operate on a dynamically changing value.
 */
public class PathLateBindingValue implements ILateBindingValue {
    private final Path path;
    private final Object rootDocument;
    private final Configuration configuration;
    private final Object result;

    public PathLateBindingValue(final Path path, final Object rootDocument, final Configuration configuration) {
        this.path = path;
        this.rootDocument = rootDocument;
        this.configuration = configuration;
        if (path instanceof CompiledPath cp && !configuration.hasEvaluationListeners()) {
            if (cp.isFastDefinite()) {
                boolean suppress = configuration.containsOption(com.jayway.jsonpath.Option.SUPPRESS_EXCEPTIONS);
                Object val = cp.evaluateDefiniteFast(rootDocument, configuration, true, suppress);
                this.result = (val == CompiledPath.NOT_FOUND) ? null : val;
            } else {
                this.result = cp.evaluateWithExactPathsOnError(rootDocument, rootDocument, configuration, false, false, true).getValue();
            }
        } else {
            this.result = path.evaluate(rootDocument, rootDocument, configuration).getValue();
        }
    }

    /**
     *
     * @return the late value
     */
    @Override
    public Object get() {
        return result;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        PathLateBindingValue that = (PathLateBindingValue) o;
        return Objects.equals(path, that.path) &&
                Objects.equals(rootDocument, that.rootDocument) &&
                Objects.equals(configuration, that.configuration);
    }
}
