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

import com.jayway.jsonpath.internal.PathRef;
import com.jayway.jsonpath.spi.json.JsonProvider;

public class ArrayIndexToken extends ArrayPathToken {

    private final ArrayIndexOperation arrayIndexOperation;

    ArrayIndexToken(final ArrayIndexOperation arrayIndexOperation) {
        this.arrayIndexOperation = arrayIndexOperation;
    }

    boolean isSingleIndexOperation() {
        return arrayIndexOperation.isSingleIndexOperation();
    }

    int getSingleIndex() {
        return arrayIndexOperation.singleIndex();
    }

    @Override
    public void evaluate(String currentPath, PathRef parent, Object model, EvaluationContextImpl ctx) {
        if (!checkArrayModel(currentPath, model, ctx))
            return;
        int[] indexes = arrayIndexOperation.indexArray();
        if (indexes.length == 1) {
            handleArrayIndex(indexes[0], currentPath, model, ctx);
        } else {
            JsonProvider jp = ctx.jsonProvider();
            int len = jp.length(model);
            for (int index : indexes) {
                int effectiveIndex = index < 0 ? len + index : index;
                if (effectiveIndex >= 0 && effectiveIndex < len) {
                    handleArrayElement(index, jp.getArrayIndex(model, effectiveIndex), currentPath, model, ctx);
                }
            }
        }
    }

    @Override
    public String getPathFragment() {
        return arrayIndexOperation.toString();
    }

    @Override
    public boolean isTokenDefinite() {
        return arrayIndexOperation.isSingleIndexOperation();
    }

    @Override
    PathToken copySingleToken() {
        return new ArrayIndexToken(arrayIndexOperation);
    }

}
