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
import com.jayway.jsonpath.Option;
import com.jayway.jsonpath.PathNotFoundException;
import com.jayway.jsonpath.internal.EvaluationAbortException;
import com.jayway.jsonpath.internal.EvaluationContext;
import com.jayway.jsonpath.internal.Path;
import com.jayway.jsonpath.internal.PathRef;
import com.jayway.jsonpath.internal.function.ParamType;
import com.jayway.jsonpath.internal.function.Parameter;
import com.jayway.jsonpath.spi.json.JsonProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collections;

public class CompiledPath implements Path {

    private static final Logger logger = LoggerFactory.getLogger(CompiledPath.class);

    /**
     * Sentinel returned by fast definite evaluation when no value was found and exceptions are suppressed
     * (or caller handles missing paths without throwing).
     */
    public static final Object NOT_FOUND = new Object();

    private final RootPathToken root;
    private final boolean isRootPath;

    // Compiled flat fast-path for simple definite paths (only single-property and single-array-index steps).
    // If non-null, fastProps[i] != null indicates a property access; fastProps[i] == null indicates an array index access fastIndices[i].
    private final String[] fastProps;
    private final int[] fastIndices;

    public CompiledPath(RootPathToken root, boolean isRootPath) {
        this.root = invertScannerFunctionRelationship(root);
        this.isRootPath = isRootPath;

        int stepCount = countSimpleDefiniteSteps(this.root);
        if (stepCount >= 0) {
            String[] props = new String[stepCount];
            int[] indices = new int[stepCount];
            PathToken t = this.root.getNext();
            int i = 0;
            while (t != null) {
                if (t instanceof PropertyPathToken ppt) {
                    props[i] = ppt.getSingleProperty();
                } else if (t instanceof ArrayIndexToken ait) {
                    indices[i] = ait.getSingleIndex();
                }
                i++;
                t = t.getNext();
            }
            this.fastProps = props;
            this.fastIndices = indices;
        } else {
            this.fastProps = null;
            this.fastIndices = null;
        }
    }

    private static int countSimpleDefiniteSteps(RootPathToken root) {
        int count = 0;
        PathToken t = root.getNext();
        while (t != null) {
            if (t instanceof PropertyPathToken ppt && ppt.singlePropertyCase()) {
                count++;
            } else if (t instanceof ArrayIndexToken ait && ait.isSingleIndexOperation()) {
                count++;
            } else {
                return -1;
            }
            t = t.getNext();
        }
        return count;
    }

    public boolean isFastDefinite() {
        return fastProps != null;
    }

    /**
     * Zero-allocation fast evaluation for simple definite paths (single-property / single-index chains).
     *
     * @return the resolved value (which may be {@code null} if explicitly null or DEFAULT_PATH_LEAF_TO_NULL),
     *         or {@link #NOT_FOUND} when the path did not match and {@code suppressExceptions} is true.
     */
    public Object evaluateDefiniteFast(Object document, Configuration configuration, boolean unwrap, boolean suppressExceptions) {
        JsonProvider jp = configuration.jsonProvider();
        Object current = document;
        String[] props = this.fastProps;
        int[] indices = this.fastIndices;
        int len = props.length;

        for (int i = 0; i < len; i++) {
            String prop = props[i];
            if (prop != null) {
                if (!jp.isMap(current)) {
                    if (suppressExceptions) {
                        return NOT_FOUND;
                    }
                    String m = current == null ? "null" : current.getClass().getName();
                    throw new PathNotFoundException(
                            "Expected to find an object with property ['" + prop + "'] in path " + buildEvalPath(i) +
                            " but found '" + m + "'. This is not a json object according to the JsonProvider: '" +
                            jp.getClass().getName() + "'.");
                }
                Object val = jp.getMapValue(current, prop);
                if (val == JsonProvider.UNDEFINED) {
                    if (i == len - 1) {
                        if (configuration.containsOption(Option.DEFAULT_PATH_LEAF_TO_NULL)) {
                            current = null;
                            break;
                        }
                        if (suppressExceptions) {
                            return NOT_FOUND;
                        }
                        throw new PathNotFoundException("No results for path: " + toString());
                    } else {
                        if (suppressExceptions) {
                            return NOT_FOUND;
                        }
                        throw new PathNotFoundException("Missing property in path " + buildEvalPath(i + 1));
                    }
                }
                current = val;
            } else {
                if (current == null) {
                    if (suppressExceptions) {
                        return NOT_FOUND;
                    }
                    throw new PathNotFoundException("The path " + buildEvalPath(i) + " is null");
                }
                if (!jp.isArray(current)) {
                    if (suppressExceptions) {
                        return NOT_FOUND;
                    }
                    throw new PathNotFoundException("Filter: [" + indices[i] + "] can only be applied to arrays. Current context is: " + current);
                }
                int idx = indices[i];
                int arrLen = jp.length(current);
                int effIdx = idx < 0 ? arrLen + idx : idx;
                if (effIdx < 0 || effIdx >= arrLen) {
                    if (suppressExceptions) {
                        return NOT_FOUND;
                    }
                    throw new PathNotFoundException("No results for path: " + toString());
                }
                current = jp.getArrayIndex(current, effIdx);
            }
        }

        if (unwrap && current != null) {
            current = jp.unwrap(current);
        }
        return current;
    }

    /**
     * Zero-allocation existence check for simple definite paths (used in filter expressions like {@code [?(@.isbn)]}).
     */
    public boolean evaluateDefiniteExists(Object document, JsonProvider jp) {
        Object current = document;
        String[] props = this.fastProps;
        int[] indices = this.fastIndices;
        int len = props.length;

        for (int i = 0; i < len; i++) {
            String prop = props[i];
            if (prop != null) {
                if (!jp.isMap(current)) {
                    return false;
                }
                Object val = jp.getMapValue(current, prop);
                if (val == JsonProvider.UNDEFINED) {
                    return false;
                }
                current = val;
            } else {
                if (current == null || !jp.isArray(current)) {
                    return false;
                }
                int idx = indices[i];
                int arrLen = jp.length(current);
                int effIdx = idx < 0 ? arrLen + idx : idx;
                if (effIdx < 0 || effIdx >= arrLen) {
                    return false;
                }
                current = jp.getArrayIndex(current, effIdx);
            }
        }
        return current != JsonProvider.UNDEFINED;
    }

    private String buildEvalPath(int upToExclusive) {
        StringBuilder sb = new StringBuilder(32);
        sb.append(root.getPathFragment());
        for (int i = 0; i < upToExclusive; i++) {
            String prop = fastProps[i];
            if (prop != null) {
                sb.append("['").append(prop).append("']");
            } else {
                sb.append('[').append(fastIndices[i]).append(']');
            }
        }
        return sb.toString();
    }

    @Override
    public boolean isRootPath() {
        return isRootPath;
    }

    /**
     * In the event the writer of the path referenced a function at the tail end of a scanner, augment the query such
     * that the root node is the function and the parameter to the function is the scanner.   This way we maintain
     * relative sanity in the path expression, functions either evaluate scalar values or arrays, they're
     * not re-entrant nor should they maintain state, they do however take parameters.
     *
     * @param path
     *      this is our old root path which will become a parameter (assuming there's a scanner terminated by a function
     *
     * @return
     *      A function with the scanner as input, or if this situation doesn't exist just the input path
     */
    private RootPathToken invertScannerFunctionRelationship(final RootPathToken path) {
        if (path.isFunctionPath() && path.next() instanceof ScanPathToken) {
            PathToken token = path;
            PathToken prior = null;
            while (null != (token = token.next()) && !(token instanceof FunctionPathToken)) {
                prior = token;
            }
            // Invert the relationship $..path.function() to $.function($..path)
            if (token instanceof FunctionPathToken fpt) {
                prior.setNext(null);
                path.setTail(prior);

                // Now generate a new parameter from our path
                Parameter parameter = new Parameter();
                parameter.setPath(new CompiledPath(path, true));
                parameter.setType(ParamType.PATH);
                fpt.setParameters(Collections.singletonList(parameter));
                RootPathToken functionRoot = new RootPathToken('$');
                functionRoot.setTail(token);
                functionRoot.setNext(token);

                // Define the function as the root
                return functionRoot;
            }
        }
        return path;
    }

    public EvaluationContextImpl evaluate(Object document, Object rootDocument, Configuration configuration, boolean forUpdate, boolean computePaths) {
        if (logger.isDebugEnabled()) {
            logger.debug("Evaluating path: {}", toString());
        }

        EvaluationContextImpl ctx = new EvaluationContextImpl(this, rootDocument, configuration, forUpdate, computePaths);
        try {
            PathRef op = forUpdate ? PathRef.createRoot(rootDocument) : PathRef.NO_OP;
            root.evaluate("", op, document, ctx);
        } catch (EvaluationAbortException abort) {}

        return ctx;
    }

    @Override
    public EvaluationContext evaluate(Object document, Object rootDocument, Configuration configuration, boolean forUpdate) {
        return evaluate(document, rootDocument, configuration, forUpdate, true);
    }

    @Override
    public EvaluationContext evaluate(Object document, Object rootDocument, Configuration configuration){
        return evaluate(document, rootDocument, configuration, false, true);
    }

    @Override
    public boolean isDefinite() {
        return root.isPathDefinite();
    }

    @Override
    public boolean isFunctionPath() {
        return root.isFunctionPath();
    }

    @Override
    public String toString() {
        return root.toString();
    }

    public RootPathToken getRoot() {
        return root;
    }
}
