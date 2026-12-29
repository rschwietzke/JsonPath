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
import com.jayway.jsonpath.Predicate;
import com.jayway.jsonpath.internal.Path;
import com.jayway.jsonpath.spi.mapper.MappingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PredicateContextImpl implements Predicate.PredicateContext {

    private static final Logger logger = LoggerFactory.getLogger(PredicateContextImpl.class);
    private static final Object NOT_CACHED = new Object();

    private Object contextDocument;
    private final Object rootDocument;
    private final Configuration configuration;
    private HashMap<Path, Object> documentPathCache;
    private final EvaluationContextImpl evaluationContext;
    private Pattern cachedPattern;
    private Matcher cachedMatcher;

    public PredicateContextImpl(Object contextDocument, Object rootDocument, Configuration configuration, HashMap<Path, Object> documentPathCache) {
        this.contextDocument = contextDocument;
        this.rootDocument = rootDocument;
        this.configuration = configuration;
        this.documentPathCache = documentPathCache;
        this.evaluationContext = null;
    }

    PredicateContextImpl(Object contextDocument, Object rootDocument, Configuration configuration, EvaluationContextImpl evaluationContext) {
        this.contextDocument = contextDocument;
        this.rootDocument = rootDocument;
        this.configuration = configuration;
        this.documentPathCache = null;
        this.evaluationContext = evaluationContext;
    }

    void setContextDocument(Object contextDocument) {
        this.contextDocument = contextDocument;
    }

    public boolean matchesPattern(Pattern pattern, String input) {
        Matcher m;
        if (cachedPattern == pattern) {
            m = cachedMatcher;
            m.reset(input);
        } else {
            m = pattern.matcher(input);
            cachedPattern = pattern;
            cachedMatcher = m;
        }
        return m.matches();
    }

    private HashMap<Path, Object> getOrCreateCache() {
        HashMap<Path, Object> cache = documentPathCache;
        if (cache == null && evaluationContext != null) {
            cache = evaluationContext.documentEvalCache();
            documentPathCache = cache;
        }
        return cache;
    }

    public Object evaluate(Path path){
        boolean suppress = configuration.containsOption(com.jayway.jsonpath.Option.SUPPRESS_EXCEPTIONS);
        boolean noListeners = !configuration.hasEvaluationListeners();
        if (path.isRootPath()) {
            HashMap<Path, Object> cache = getOrCreateCache();
            Object cached = cache.getOrDefault(path, NOT_CACHED);
            if (cached != NOT_CACHED) {
                if (logger.isDebugEnabled()) {
                    logger.debug("Using cached result for root path: {}", path);
                }
                return cached;
            }
            Object result;
            if (noListeners && path instanceof CompiledPath cp && cp.isFastDefinite()) {
                result = cp.evaluateDefiniteFast(rootDocument, configuration, true, suppress);
                if (result == CompiledPath.NOT_FOUND) {
                    result = null;
                }
            } else {
                result = path.evaluate(rootDocument, rootDocument, configuration).getValue();
            }
            cache.put(path, result);
            return result;
        } else {
            if (noListeners && path instanceof CompiledPath cp && cp.isFastDefinite()) {
                Object result = cp.evaluateDefiniteFast(contextDocument, configuration, true, suppress);
                return result == CompiledPath.NOT_FOUND ? null : result;
            }
            return path.evaluate(contextDocument, rootDocument, configuration).getValue();
        }
    }

    /**
     * Evaluates a path without throwing {@link com.jayway.jsonpath.PathNotFoundException} for simple definite paths;
     * returns {@link CompiledPath#NOT_FOUND} when absent (or {@code null} when {@link com.jayway.jsonpath.Option#SUPPRESS_EXCEPTIONS}
     * is enabled, matching {@link EvaluationContextImpl#getValue()}).
     */
    public Object evaluateOrUndefined(Path path) {
        boolean suppress = configuration.containsOption(com.jayway.jsonpath.Option.SUPPRESS_EXCEPTIONS);
        boolean noListeners = !configuration.hasEvaluationListeners();
        if (path.isRootPath()) {
            HashMap<Path, Object> cache = getOrCreateCache();
            Object cached = cache.getOrDefault(path, NOT_CACHED);
            if (cached != NOT_CACHED) {
                if (logger.isDebugEnabled()) {
                    logger.debug("Using cached result for root path: {}", path);
                }
                return cached;
            }
            Object result;
            if (noListeners && path instanceof CompiledPath cp && cp.isFastDefinite()) {
                result = cp.evaluateDefiniteFast(rootDocument, configuration, true, true);
            } else if (noListeners && path instanceof CompiledPath cp) {
                result = cp.evaluateWithExactPathsOnError(rootDocument, rootDocument, configuration, false, false, true).getValue();
            } else {
                result = path.evaluate(rootDocument, rootDocument, configuration).getValue();
            }
            if (result == CompiledPath.NOT_FOUND && suppress) {
                result = null;
            }
            if (result != CompiledPath.NOT_FOUND) {
                cache.put(path, result);
            }
            return result;
        } else {
            Object result;
            if (noListeners && path instanceof CompiledPath cp && cp.isFastDefinite()) {
                result = cp.evaluateDefiniteFast(contextDocument, configuration, true, true);
            } else if (noListeners && path instanceof CompiledPath cp) {
                result = cp.evaluateWithExactPathsOnError(contextDocument, rootDocument, configuration, false, false, true).getValue();
            } else {
                result = path.evaluate(contextDocument, rootDocument, configuration).getValue();
            }
            if (result == CompiledPath.NOT_FOUND && suppress) {
                return null;
            }
            return result;
        }
    }

    public HashMap<Path, Object> documentPathCache() {
        return getOrCreateCache();
    }

    @Override
    public Object item() {
        return contextDocument;
    }

    @Override
    public <T> T item(Class<T> clazz) throws MappingException {
        return configuration.mappingProvider().map(contextDocument, clazz, configuration);
    }

    @Override
    public Object root() {
        return rootDocument;
    }

    @Override
    public Configuration configuration() {
        return configuration;
    }

}