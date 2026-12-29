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
import com.jayway.jsonpath.EvaluationListener;
import com.jayway.jsonpath.Option;
import com.jayway.jsonpath.PathNotFoundException;
import com.jayway.jsonpath.internal.EvaluationAbortException;
import com.jayway.jsonpath.internal.EvaluationContext;
import com.jayway.jsonpath.internal.Path;
import com.jayway.jsonpath.internal.PathRef;
import com.jayway.jsonpath.spi.json.JsonProvider;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

import static com.jayway.jsonpath.internal.Utils.notNull;

/**
 *
 */
public class EvaluationContextImpl implements EvaluationContext {

    private static final EvaluationAbortException ABORT_EVALUATION = new EvaluationAbortException();

    private final Configuration configuration;
    private final JsonProvider jsonProvider;
    private final Object valueResult;
    private final Object pathResult;
    private final Path path;
    private final Object rootDocument;
    private final List<PathRef> updateOperations;
    private HashMap<Path, Object> documentEvalCache;
    private final boolean forUpdate;
    private final boolean suppressExceptions;
    private final boolean computePaths;
    private final boolean computeValues;
    private final boolean hasEvaluationListeners;
    private int resultIndex = 0;
    private int upstreamArrayIndex = -1;
    private PathToken upstreamArrayTarget = null;


    public RootPathToken getRoot(){
        return ((CompiledPath) path).getRoot();
    }

    public EvaluationContextImpl(Path path, Object rootDocument, Configuration configuration, boolean forUpdate) {
        this(path, rootDocument, configuration, forUpdate, true, true);
    }

    public EvaluationContextImpl(Path path, Object rootDocument, Configuration configuration, boolean forUpdate, boolean computePaths) {
        this(path, rootDocument, configuration, forUpdate, computePaths, true);
    }

    public EvaluationContextImpl(Path path, Object rootDocument, Configuration configuration, boolean forUpdate, boolean computePaths, boolean computeValues) {
        notNull(path, "path can not be null");
        notNull(rootDocument, "root can not be null");
        notNull(configuration, "configuration can not be null");
        this.forUpdate = forUpdate;
        this.path = path;
        this.rootDocument = rootDocument;
        this.configuration = configuration;
        this.jsonProvider = configuration.jsonProvider();
        this.hasEvaluationListeners = configuration.hasEvaluationListeners();
        this.computePaths = computePaths || this.hasEvaluationListeners;
        this.computeValues = computeValues || forUpdate || this.hasEvaluationListeners;
        this.valueResult = this.computeValues ? this.jsonProvider.createArray() : null;
        this.pathResult = this.computePaths ? this.jsonProvider.createArray() : null;
        this.updateOperations = forUpdate ? new ArrayList<>() : null;
        this.suppressExceptions = configuration.containsOption(Option.SUPPRESS_EXCEPTIONS);
    }

    public HashMap<Path, Object> documentEvalCache() {
        HashMap<Path, Object> cache = documentEvalCache;
        if (cache == null) {
            cache = new HashMap<>(4);
            documentEvalCache = cache;
        }
        return cache;
    }

    public boolean forUpdate(){
        return forUpdate;
    }

    public boolean computePaths() {
        return computePaths;
    }

    public boolean isEmpty() {
        return resultIndex == 0;
    }

    public boolean containsOption(Option option) {
        return configuration.containsOption(option);
    }

    int upstreamArrayIndex() {
        return upstreamArrayIndex;
    }

    PathToken upstreamArrayTarget() {
        return upstreamArrayTarget;
    }

    void setUpstreamArrayIndex(int idx, PathToken target) {
        this.upstreamArrayIndex = idx;
        this.upstreamArrayTarget = target;
    }

    void ensureResultCapacity(int additional, boolean exactLeaf) {
        if (additional <= 10 || hasEvaluationListeners) {
            return;
        }
        int bounded = exactLeaf ? additional : Math.min(additional, 1024);
        int target = resultIndex + bounded;
        if (valueResult instanceof ArrayList<?> list) {
            list.ensureCapacity(target);
        }
        if (pathResult instanceof ArrayList<?> list) {
            list.ensureCapacity(target);
        }
    }

    public void addResult(String path, PathRef operation, Object model) {
        if (forUpdate) {
            updateOperations.add(operation);
        }

        if (computeValues) {
            jsonProvider.setArrayIndex(valueResult, resultIndex, model);
        }
        if (computePaths) {
            jsonProvider.setArrayIndex(pathResult, resultIndex, path);
        }
        resultIndex++;
        if (hasEvaluationListeners) {
            int idx = resultIndex - 1;
            for (EvaluationListener listener : configuration.getEvaluationListeners()) {
                EvaluationListener.EvaluationContinuation continuation = listener.resultFound(new FoundResultImpl(idx, path, model));
                if (EvaluationListener.EvaluationContinuation.ABORT == continuation) {
                    throw ABORT_EVALUATION;
                }
            }
        }
    }

    public JsonProvider jsonProvider() {
        return jsonProvider;
    }

    public Set<Option> options() {
        return configuration.getOptions();
    }

    @Override
    public Configuration configuration() {
        return configuration;
    }

    @Override
    public Object rootDocument() {
        return rootDocument;
    }

    public Collection<PathRef> updateOperations(){
        if (updateOperations == null || updateOperations.isEmpty()) {
            return Collections.emptyList();
        }
        Collections.sort(updateOperations);
        return Collections.unmodifiableCollection(updateOperations);
    }


    @SuppressWarnings("unchecked")
    @Override
    public <T> T getValue() {
        return getValue(true);
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> T getValue(boolean unwrap) {
        if (path.isDefinite()) {
            if (resultIndex == 0) {
                if (suppressExceptions) {
                    return null;
                }
                throw new PathNotFoundException("No results for path: " + path.toString());
            }
            int len = jsonProvider.length(valueResult);
            Object value = (len > 0) ? jsonProvider.getArrayIndex(valueResult, len - 1) : null;
            if (value != null && unwrap){
              value = jsonProvider.unwrap(value);
            }
            return (T) value;
        }
        return (T) valueResult;
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> T getPath() {
        if (resultIndex == 0) {
            if (suppressExceptions) {
                return null;
            }
            throw new PathNotFoundException("No results for path: " + path.toString());
        }
        return (T) pathResult;
    }

    @Override
    public List<String> getPathList() {
        if (resultIndex == 0 || pathResult == null) {
            return new ArrayList<>(0);
        }
        List<String> res = new ArrayList<>(resultIndex);
        Iterable<?> objects = jsonProvider.toIterable(pathResult);
        for (Object o : objects) {
            res.add((String) o);
        }
        return res;
    }

    private record FoundResultImpl(int index, String path, Object result) implements EvaluationListener.FoundResult {
    }

}
