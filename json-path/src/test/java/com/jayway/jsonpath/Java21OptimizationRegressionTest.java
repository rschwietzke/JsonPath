package com.jayway.jsonpath;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.LongSerializationPolicy;
import com.jayway.jsonpath.internal.DefaultsImpl;
import com.jayway.jsonpath.internal.EvaluationContext;
import com.jayway.jsonpath.internal.Path;
import com.jayway.jsonpath.internal.Utils;
import com.jayway.jsonpath.internal.path.PathCompiler;
import com.jayway.jsonpath.spi.cache.LRUCache;
import com.jayway.jsonpath.spi.json.GsonJsonProvider;
import com.jayway.jsonpath.spi.json.JacksonJsonNodeJsonProvider;
import com.jayway.jsonpath.spi.json.JacksonJsonProvider;
import com.jayway.jsonpath.spi.json.JakartaJsonProvider;
import com.jayway.jsonpath.spi.json.JsonSmartJsonProvider;
import com.jayway.jsonpath.spi.mapper.GsonMappingProvider;
import com.jayway.jsonpath.spi.mapper.JacksonMappingProvider;
import com.jayway.jsonpath.spi.mapper.JakartaMappingProvider;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class Java21OptimizationRegressionTest extends BaseTest {

    @Test
    public void compiled_sum_with_wildcard_path_parameter_is_reusable() {
        JsonPath compiled = JsonPath.compile("$.sum($.items[*].price)");
        Object doc1 = Configuration.defaultConfiguration().jsonProvider()
                .parse("{\"items\":[{\"price\":10.0},{\"price\":20.5}]}");
        Object doc2 = Configuration.defaultConfiguration().jsonProvider()
                .parse("{\"items\":[{\"price\":1.0},{\"price\":2.0},{\"price\":3.0}]}");

        assertThat((Double) compiled.read(doc1)).isEqualTo(30.5);
        assertThat((Double) compiled.read(doc1)).isEqualTo(30.5);
        assertThat((Double) compiled.read(doc2)).isEqualTo(6.0);
        assertThat((Double) compiled.read(doc1)).isEqualTo(30.5);
    }

    @Test
    public void compiled_length_with_path_parameter_is_reusable() {
        JsonPath compiled = JsonPath.compile("$.length($.items)");
        Object doc1 = Configuration.defaultConfiguration().jsonProvider()
                .parse("{\"items\":[1,2,3]}");
        Object doc2 = Configuration.defaultConfiguration().jsonProvider()
                .parse("{\"items\":[1,2,3,4,5]}");

        assertThat((Integer) compiled.read(doc1)).isEqualTo(3);
        assertThat((Integer) compiled.read(doc2)).isEqualTo(5);
        assertThat((Integer) compiled.read(doc1)).isEqualTo(3);
    }

    @Test
    public void fast_definite_read_handles_options_and_edge_cases() {
        String json = "{\"a\":{\"b\":[{\"x\":1,\"n\":null},{\"x\":2}]}}";
        Object doc = Configuration.defaultConfiguration().jsonProvider().parse(json);

        assertThat((Integer) JsonPath.compile("$.a.b[0].x").read(doc)).isEqualTo(1);
        assertThat((Integer) JsonPath.compile("$.a.b[-1].x").read(doc)).isEqualTo(2);
        assertThat((Object) JsonPath.compile("$.a.b[0].n").read(doc)).isNull();

        Configuration suppress = Configuration.builder().options(Option.SUPPRESS_EXCEPTIONS).build();
        assertThat((Object) JsonPath.compile("$.a.b[5].x").read(doc, suppress)).isNull();
        assertThat((Object) JsonPath.compile("$.a.b[0].missing").read(doc, suppress)).isNull();
        assertThat((Object) JsonPath.compile("$.a.missing.x").read(doc, suppress)).isNull();

        Configuration defaultNull = Configuration.builder().options(Option.DEFAULT_PATH_LEAF_TO_NULL).build();
        assertThat((Object) JsonPath.compile("$.a.b[0].missing").read(doc, defaultNull)).isNull();

        Configuration alwaysList = Configuration.builder().options(Option.ALWAYS_RETURN_LIST).build();
        assertThat((List<Integer>) JsonPath.compile("$.a.b[0].x").read(doc, alwaysList)).containsExactly(1);

        assertThatThrownBy(() -> JsonPath.compile("$.a.b[0].missing").read(doc))
                .isInstanceOf(PathNotFoundException.class);
        assertThatThrownBy(() -> JsonPath.compile("$.a.b[99].x").read(doc))
                .isInstanceOf(PathNotFoundException.class);
    }

    @Test
    public void fast_filters_preserve_exact_semantics() {
        String json = """
                {
                  "limit": 15.0,
                  "items": [
                    {"id": 1, "cat": "books", "price": 10.0, "strPrice": "10", "active": true, "opt": null, "tags": ["sale", "new"], "title": "Pro Guide"},
                    {"id": 2, "cat": "music", "price": 15.0, "strPrice": "15", "active": false, "tags": ["classic"], "title": "Basic Album"},
                    {"id": 3, "cat": "books", "price": 25.5, "strPrice": "25.5", "active": true, "opt": "ok", "tags": ["sale"], "title": "pro manual"},
                    {"id": 4, "cat": "toys", "price": 9007199254740993, "active": true, "tags": ["kids"], "title": "Big Number"}
                  ]
                }
                """;
        Object doc = Configuration.defaultConfiguration().jsonProvider().parse(json);

        // Exists check must treat explicit null as existing, absent as non-existing
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.opt)].id")).containsExactly(1, 3);
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(!@.opt)].id")).containsExactly(2, 4);

        // Numeric and string-to-number cross-type equality vs type-safe equality
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.strPrice == 10)].id")).containsExactly(1);
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.strPrice === 10)].id")).isEmpty();
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.price == '10')].id")).containsExactly(1);
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.price === '10')].id")).isEmpty();

        // Large long (> 2^53) precision check
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.price > 9007199254740992)].id")).containsExactly(4);
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.price == 9007199254740992)].id")).isEmpty();

        // Path-vs-path root reference
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.price < $.limit)].id")).containsExactly(1);
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.price <= $.limit)].id")).containsExactly(1, 2);

        // Regex with reused Matcher across items
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.title =~ /.*pro.*/i)].id")).containsExactly(1, 3);

        // IN / NIN / CONTAINS
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.cat in ['books', 'music'])].id")).containsExactly(1, 2, 3);
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.cat nin ['books', 'music'])].id")).containsExactly(4);
        assertThat((List<Integer>) JsonPath.read(doc, "$.items[?(@.tags contains 'sale')].id")).containsExactly(1, 3);
    }

    @Test
    public void as_path_list_does_not_break_filter_subqueries_across_providers() {
        String json = "{\"items\":[{\"title\":\"A\",\"price\":10,\"tags\":[\"sale\",\"featured\"]},{\"title\":\"B\",\"price\":30,\"tags\":[\"regular\"]}]}";

        Configuration smartPathList = Configuration.builder().options(Option.AS_PATH_LIST).build();
        List<String> smartPaths = JsonPath.using(smartPathList).parse(json)
                .read("$.items[?(@.tags[*] contains 'sale')].title");
        assertThat(smartPaths).containsExactly("$['items'][0]['title']");

        Configuration gsonPathList = Configuration.builder()
                .jsonProvider(new GsonJsonProvider())
                .mappingProvider(new GsonMappingProvider())
                .options(Option.AS_PATH_LIST)
                .build();
        Object gsonPaths = JsonPath.using(gsonPathList).parse(json)
                .read("$.items[?(@.tags[*] contains 'sale')].title");
        assertThat(gsonPathList.jsonProvider().length(gsonPaths)).isEqualTo(1);
        assertThat(gsonPathList.jsonProvider().unwrap(gsonPathList.jsonProvider().getArrayIndex(gsonPaths, 0)))
                .isEqualTo("$['items'][0]['title']");
    }

    @Test
    public void deep_scan_array_index_with_multistep_tail_and_concurrency() throws Exception {
        String json = """
                {
                  "groups": [
                    {"sub": {"a": "first"}, "a": "direct0"},
                    {"sub": {"a": "second"}, "a": "direct1"}
                  ],
                  "nested": {
                    "arr": [
                      {"sub": {"a": "nestedFirst"}, "a": "nestedDirect0"},
                      {"sub": {"a": "nestedSecond"}, "a": "nestedDirect1"}
                    ]
                  }
                }
                """;
        Object doc = Configuration.defaultConfiguration().jsonProvider().parse(json);
        JsonPath multiStep = JsonPath.compile("$..[0].sub.a");
        JsonPath singleStep = JsonPath.compile("$..[0].a");

        // Matches exact upstream ScanPathToken.walkArray behavior without dropping multi-step results or mutating shared tokens
        assertThat((List<String>) multiStep.read(doc)).containsExactly("first", "second", "nestedFirst", "nestedSecond");
        assertThat((List<String>) singleStep.read(doc)).containsExactly("direct0", "nestedDirect0");

        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < 500; i++) {
                        assertThat((List<String>) multiStep.read(doc))
                                .containsExactly("first", "second", "nestedFirst", "nestedSecond");
                        assertThat((List<String>) singleStep.read(doc))
                                .containsExactly("direct0", "nestedDirect0");
                    }
                } catch (Throwable ex) {
                    failure.compareAndSet(null, ex);
                }
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        assertThat(failure.get()).isNull();
    }

    @Test
    public void null_document_and_null_configuration_throw_illegal_argument_exception() {
        Object doc = Configuration.defaultConfiguration().jsonProvider().parse("{\"a\":1}");
        Configuration suppress = Configuration.builder().options(Option.SUPPRESS_EXCEPTIONS).build();

        assertThatThrownBy(() -> JsonPath.compile("$").read((Object) null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JsonPath.compile("$.a").read((Object) null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JsonPath.compile("$.a").read((Object) null, suppress))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JsonPath.compile("$.a").read(doc, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    public void suppress_exceptions_is_respected_in_filters_and_functions() {
        String json = "{\"items\":[{\"id\":1,\"x\":null},{\"id\":2}]}";
        Configuration suppress = Configuration.builder().options(Option.SUPPRESS_EXCEPTIONS).build();
        Configuration strict = Configuration.defaultConfiguration();

        // Under strict mode, missing @.x evaluates to UNDEFINED (!= null), matching only id=1
        assertThat((List<Integer>) JsonPath.using(strict).parse(json).read("$.items[?(@.x == null)].id"))
                .containsExactly(1);

        // Under SUPPRESS_EXCEPTIONS, missing @.x evaluates to null (NULL_NODE == NULL_NODE), matching id=1 and id=2
        assertThat((List<Integer>) JsonPath.using(suppress).parse(json).read("$.items[?(@.x == null)].id"))
                .containsExactly(1, 2);

        // PredicateContext.evaluate(missingPath) returns null under SUPPRESS_EXCEPTIONS instead of throwing
        Path missingPath = PathCompiler.compile("@.missing");
        List<Integer> customMatched = JsonPath.using(suppress).parse(json)
                .read("$.items[?].id", ctx -> ((com.jayway.jsonpath.internal.path.PredicateContextImpl) ctx).evaluate(missingPath) == null);
        assertThat(customMatched).containsExactly(1, 2);
    }

    @Test
    public void path_not_found_exception_messages_preserve_exact_evaluated_path() {
        Object arrayDoc = Configuration.defaultConfiguration().jsonProvider()
                .parse("[{\"a\":1},{\"b\":2}]");
        Configuration requireProps = Configuration.builder().options(Option.REQUIRE_PROPERTIES).build();

        assertThatThrownBy(() -> JsonPath.using(requireProps).parse(arrayDoc).read("$[*].a"))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("No results for path: $[1]['a']");

        Object objDoc = Configuration.defaultConfiguration().jsonProvider().parse("{\"a\":123}");
        assertThatThrownBy(() -> JsonPath.compile("$[\"a\"][\"b\"]").read(objDoc))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessageContaining("Expected to find an object with property [\"b\"] in path $['a']");

        Configuration gsonCfg = Configuration.builder()
                .jsonProvider(new GsonJsonProvider())
                .mappingProvider(new GsonMappingProvider())
                .build();
        assertThatThrownBy(() -> JsonPath.using(gsonCfg).parse("{\"a\":{}}").read("$.a.missing.leaf"))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("Missing property in path $['a']['missing']");
    }

    @Test
    public void concurrent_parameterized_functions_and_cross_provider_json_parameters() throws Exception {
        JsonPath sumPath = JsonPath.compile("$.sum($.items[*].price)");
        JsonPath lenPath = JsonPath.compile("$.length($.items)");

        int threads = 6;
        List<Object> docs = new ArrayList<>(threads);
        for (int t = 0; t < threads; t++) {
            StringBuilder sb = new StringBuilder("{\"items\":[");
            int count = t + 2;
            for (int i = 0; i < count; i++) {
                if (i > 0) sb.append(',');
                sb.append("{\"price\":").append(t + 1).append('}');
            }
            sb.append("]}");
            docs.add(Configuration.defaultConfiguration().jsonProvider().parse(sb.toString()));
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        for (int t = 0; t < threads; t++) {
            final int tid = t;
            final Object doc = docs.get(tid);
            final int expectedLen = tid + 2;
            final double expectedSum = expectedLen * (tid + 1.0);
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < 1000; i++) {
                        assertThat((Double) sumPath.read(doc)).isEqualTo(expectedSum);
                        assertThat((Integer) lenPath.read(doc)).isEqualTo(expectedLen);
                    }
                } catch (Throwable ex) {
                    failure.compareAndSet(null, ex);
                }
            });
        }
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        assertThat(failure.get()).isNull();

        // Verify cached JSON parameter function works cleanly across different JsonProviders
        String appendQuery = "$.arr.append({\"added\":1})";
        List<Object> smartRes = JsonPath.parse("{\"arr\":[0]}").read(appendQuery);
        assertThat(smartRes).hasSize(2);

        Configuration gsonCfg = Configuration.builder()
                .jsonProvider(new GsonJsonProvider())
                .mappingProvider(new GsonMappingProvider())
                .build();
        Object gsonRes = JsonPath.using(gsonCfg).parse("{\"arr\":[0]}").read(appendQuery);
        assertThat(gsonCfg.jsonProvider().length(gsonRes)).isEqualTo(2);
    }

    @Test
    public void sequence_functions_check_bounds_across_providers_and_handle_single_element_last() {
        Configuration jacksonNodeCfg = Configuration.builder()
                .jsonProvider(new JacksonJsonNodeJsonProvider())
                .mappingProvider(new JacksonMappingProvider())
                .build();

        assertThat((Integer) JsonPath.using(jacksonNodeCfg).parse("{\"a\":[42]}").read("$.a.last()"))
                .isEqualTo(42);
        assertThatThrownBy(() -> JsonPath.using(jacksonNodeCfg).parse("{\"a\":[]}").read("$.a.first()"))
                .isInstanceOf(IndexOutOfBoundsException.class);
        assertThatThrownBy(() -> JsonPath.using(jacksonNodeCfg).parse("{\"a\":[1,2]}").read("$.a.index(5)"))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    public void criteria_mutation_after_evaluation_rebuilds_expression_node() {
        Object doc = Configuration.defaultConfiguration().jsonProvider()
                .parse("[{\"price\":10},{\"price\":20},{\"price\":30}]");

        Criteria c = Criteria.where("price").lt(15);
        Filter f = Filter.filter(c);
        assertThat((List<Map<String, Object>>) JsonPath.read(doc, "$[?]", f)).hasSize(1);

        // Mutate Criteria in place and re-evaluate
        c.lt(25);
        assertThat((List<Map<String, Object>>) JsonPath.read(doc, "$[?]", f)).hasSize(2);
    }

    @Test
    public void contains_fast_path_preserves_quoted_and_nested_element_semantics() {
        Object quotedElemDoc = Configuration.defaultConfiguration().jsonProvider()
                .parse("[{\"id\":1,\"tags\":[\"'sale'\"]},{\"id\":2,\"tags\":[\"other\"]}]");
        // ValueNode.toValueNode("'sale'") unquotes "'sale'" into StringNode("sale")
        assertThat((List<Integer>) JsonPath.read(quotedElemDoc, "$[?(@.tags contains 'sale')].id"))
                .containsExactly(1);

        Object nestedObjElemDoc = Configuration.defaultConfiguration().jsonProvider()
                .parse("[{\"id\":1,\"tags\":[\"sale\",{\"nested\":true}]}]");
        assertThatThrownBy(() -> JsonPath.read(nestedObjElemDoc, "$[?(@.tags contains 'sale')].id"))
                .isInstanceOf(JsonPathException.class);
    }

    @Test
    public void custom_predicates_in_filter_and_criteria_matches_get_isolated_contexts() {
        Object doc = Configuration.defaultConfiguration().jsonProvider()
                .parse("[{\"id\":1},{\"id\":2},{\"id\":3}]");

        List<Predicate.PredicateContext> capturedFromFilter = new ArrayList<>();
        Filter customFilter = Filter.filter(ctx -> {
            capturedFromFilter.add(ctx);
            return true;
        });
        JsonPath.read(doc, "$[?]", customFilter);
        assertThat(capturedFromFilter).hasSize(3);
        assertThat(capturedFromFilter.stream().map(c -> (Integer) ((Map<?, ?>) c.item()).get("id")).toList())
                .containsExactly(1, 2, 3);

        List<Predicate.PredicateContext> capturedFromCriteria = new ArrayList<>();
        Criteria customCriteria = Criteria.where("id").matches(ctx -> {
            capturedFromCriteria.add(ctx);
            return true;
        });
        JsonPath.read(doc, "$[?]", Filter.filter(customCriteria));
        assertThat(capturedFromCriteria).hasSize(3);
        assertThat(capturedFromCriteria.stream().map(c -> (Integer) ((Map<?, ?>) c.item()).get("id")).toList())
                .containsExactly(1, 2, 3);
    }

    @Test
    public void custom_gson_and_provider_subclasses_are_respected() {
        Gson customGson = new GsonBuilder()
                .setLongSerializationPolicy(LongSerializationPolicy.STRING)
                .create();
        Configuration customGsonCfg = Configuration.builder()
                .jsonProvider(new GsonJsonProvider(customGson))
                .mappingProvider(new GsonMappingProvider(customGson))
                .build();

        Object updated = JsonPath.using(customGsonCfg).parse("{\"id\":0}").set("$.id", 1234567890123L).json();
        com.google.gson.JsonPrimitive idPrim = JsonPath.using(customGsonCfg).parse(updated).read("$.id");
        assertThat(idPrim.isString()).isTrue();
        assertThat(idPrim.getAsString()).isEqualTo("1234567890123");

        JsonSmartJsonProvider customSubclass = new JsonSmartJsonProvider() {
            @Override
            public Object getMapValue(Object obj, String key) {
                Object v = super.getMapValue(obj, key);
                return (v instanceof String s) ? s.toUpperCase() : v;
            }
        };
        Configuration subclassCfg = Configuration.builder().jsonProvider(customSubclass).build();
        assertThat((String) JsonPath.using(subclassCfg).parse("{\"name\":\"alice\"}").read("$.name"))
                .isEqualTo("ALICE");
    }

    @Test
    public void unescape_cache_null_and_defaults_edge_cases() {
        String plain = "no_escapes_here";
        assertThat(Utils.unescape(plain)).isSameAs(plain);
        assertThat(Utils.unescape("hello\\u0041world")).isEqualTo("helloAworld");
        assertThatThrownBy(() -> Utils.unescape("\\uZZZZ"))
                .isInstanceOf(JsonPathException.class)
                .hasCauseInstanceOf(NumberFormatException.class);

        LRUCache cache = new LRUCache(10);
        assertThatThrownBy(() -> cache.put("$.a", null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> cache.put(null, JsonPath.compile("$.a"))).isInstanceOf(NullPointerException.class);

        Set<Option> defaultOpts = DefaultsImpl.INSTANCE.options();
        defaultOpts.add(Option.SUPPRESS_EXCEPTIONS);
        assertThat(defaultOpts).containsExactly(Option.SUPPRESS_EXCEPTIONS);

        EvaluationContext emptyCtx = PathCompiler.compile("$.items[?(@.id == 99)]")
                .evaluate(Map.of("items", List.of()), Map.of("items", List.of()), Configuration.defaultConfiguration());
        List<String> emptyPaths = emptyCtx.getPathList();
        emptyPaths.add("mutable");
        assertThat(emptyPaths).containsExactly("mutable");
    }

    @Test
    public void lru_cache_is_thread_safe_under_concurrent_access() throws Exception {
        LRUCache cache = new LRUCache(50);
        JsonPath dummy = JsonPath.compile("$.a");
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();

        for (int t = 0; t < threads; t++) {
            final int tid = t;
            pool.submit(() -> {
                try {
                    start.await();
                    for (int i = 0; i < 5000; i++) {
                        String key = "$.k" + ((tid * 31 + i) % 100);
                        if (cache.get(key) == null) {
                            cache.put(key, dummy);
                        }
                        if (i % 50 == 0) {
                            cache.remove("$.k" + (i % 100));
                        }
                    }
                } catch (Throwable ex) {
                    failure.compareAndSet(null, ex);
                }
            });
        }

        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        assertThat(failure.get()).isNull();
        assertThat(cache.size()).isLessThanOrEqualTo(50);
    }

    @Test
    public void deep_scan_array_index_with_leaf_wildcard_respects_target_index_across_providers() {
        String json = "{\"arr\":[{\"a\":1,\"b\":2},{\"c\":3,\"d\":4}]}";

        assertThat((List<Integer>) JsonPath.read(json, "$..[0].*")).containsExactly(1, 2);

        Configuration jacksonCfg = Configuration.builder()
                .jsonProvider(new JacksonJsonProvider())
                .mappingProvider(new JacksonMappingProvider())
                .build();
        assertThat((List<Integer>) JsonPath.using(jacksonCfg).parse(json).read("$..[0].*"))
                .containsExactly(1, 2);

        Configuration asPathListCfg = Configuration.builder().options(Option.AS_PATH_LIST).build();
        assertThat((List<String>) JsonPath.using(asPathListCfg).parse(json).read("$..[0].*"))
                .containsExactly("$['arr'][0]['a']", "$['arr'][0]['b']");

        Configuration gsonCfg = Configuration.builder()
                .jsonProvider(new GsonJsonProvider())
                .mappingProvider(new GsonMappingProvider())
                .build();
        Object gsonRes = JsonPath.using(gsonCfg).parse(json).read("$..[0].*");
        assertThat(gsonCfg.jsonProvider().length(gsonRes)).isEqualTo(2);
    }

    @Test
    public void evaluation_listeners_and_custom_predicates_are_not_reinvoked_on_path_not_found() {
        String arrayJson = "[{\"a\":1},{\"b\":2}]";

        List<String> listenerEvents = new ArrayList<>();
        Configuration listenerReqCfg = Configuration.builder()
                .options(Option.REQUIRE_PROPERTIES)
                .evaluationListener(found -> {
                    listenerEvents.add(found.index() + ":" + found.path() + "=" + found.result());
                    return EvaluationListener.EvaluationContinuation.CONTINUE;
                })
                .build();

        assertThatThrownBy(() -> JsonPath.using(listenerReqCfg).parse(arrayJson).read("$[*].a"))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("No results for path: $[1]['a']");
        assertThat(listenerEvents).containsExactly("0:$[0]['a']=1");

        AtomicInteger totalSeen = new AtomicInteger();
        Configuration statefulAbortCfg = Configuration.builder()
                .options(Option.REQUIRE_PROPERTIES)
                .evaluationListener(found -> totalSeen.incrementAndGet() >= 2
                        ? EvaluationListener.EvaluationContinuation.ABORT
                        : EvaluationListener.EvaluationContinuation.CONTINUE)
                .build();
        assertThatThrownBy(() -> JsonPath.using(statefulAbortCfg).parse(arrayJson).read("$[*].a"))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("No results for path: $[1]['a']");

        AtomicInteger customPredCalls = new AtomicInteger();
        Configuration reqCfg = Configuration.builder().options(Option.REQUIRE_PROPERTIES).build();
        assertThatThrownBy(() -> JsonPath.using(reqCfg).parse(arrayJson).read("$[?].a", ctx -> {
            customPredCalls.incrementAndGet();
            return true;
        }))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("No results for path: $[1]['a']");
        assertThat(customPredCalls.get()).isEqualTo(2);

        // Also verify Criteria mutated to .matches(customPred) after compile() is only invoked once per item
        AtomicInteger mutatedCriteriaCalls = new AtomicInteger();
        Criteria c = Criteria.where("a").exists(true);
        JsonPath compiledWithCriteria = JsonPath.compile("$[?].a", Filter.filter(c));
        c.matches(ctx -> {
            mutatedCriteriaCalls.incrementAndGet();
            return true;
        });
        assertThatThrownBy(() -> compiledWithCriteria.read(
                Configuration.defaultConfiguration().jsonProvider().parse(arrayJson), reqCfg))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("No results for path: $[1]['a']");
        assertThat(mutatedCriteriaCalls.get()).isEqualTo(2);
    }

    @Test
    public void exact_path_not_found_messages_across_update_operations_and_function_parameters() {
        assertThatThrownBy(() -> JsonPath.parse("{\"a\":{}}").map("$.a.missing.leaf", (v, c) -> v))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("Missing property in path $['a']['missing']");

        assertThatThrownBy(() -> JsonPath.parse("{\"a\":{\"b\":123}}").map("$.a.b.c", (v, c) -> v))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessageContaining("Expected to find an object with property ['c'] in path $['a']['b']");

        Object setDoc = Configuration.defaultConfiguration().jsonProvider().parse("{\"a\":{}}");
        assertThatThrownBy(() -> JsonPath.compile("$.a.missing.leaf").set(setDoc, 1, Configuration.defaultConfiguration()))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("Missing property in path $['a']['missing']");

        Object nullArrDoc = Configuration.defaultConfiguration().jsonProvider().parse("{\"a\":{\"arr\":null}}");
        assertThatThrownBy(() -> JsonPath.compile("$.a.arr[0]").set(nullArrDoc, 1, Configuration.defaultConfiguration()))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("The path $['a']['arr'] is null");

        Configuration reqCfg = Configuration.builder().options(Option.REQUIRE_PROPERTIES).build();
        assertThatThrownBy(() -> JsonPath.using(reqCfg).parse("{\"items\":[{\"price\":10},{}]}").read("$.sum($.items[*].price)"))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("No results for path: $['items'][1]['price']");

        assertThatThrownBy(() -> JsonPath.using(reqCfg).parse("{\"items\":[{\"a\":1},{}]}").read("$.length($.items[*].a)"))
                .isInstanceOf(PathNotFoundException.class)
                .hasMessage("No results for path: $['items'][1]['a']");

        assertThat((Integer) JsonPath.read("{}", "$.length(\"hello\")")).isEqualTo(5);
    }

    @Test
    public void fast_filter_modes_preserve_unconvertible_pojo_exceptions_and_offset_date_time_semantics() {
        Map<String, Object> pojoDoc = Map.of("items", List.of(Map.of("id", 1, "obj", UUID.randomUUID())));

        assertThatThrownBy(() -> JsonPath.read(pojoDoc, "$.items[?(@.obj == 'test')].id"))
                .isInstanceOf(JsonPathException.class);
        assertThatThrownBy(() -> JsonPath.read(pojoDoc, "$.items[?(@.obj != 42)].id"))
                .isInstanceOf(JsonPathException.class);
        assertThatThrownBy(() -> JsonPath.read(pojoDoc, "$.items[?(@.obj == true)].id"))
                .isInstanceOf(JsonPathException.class);

        OffsetDateTime odt = OffsetDateTime.of(2000, 2, 1, 1, 1, 1, 1, ZoneOffset.UTC);
        Map<String, Object> odtDoc = Map.of("items", List.of(Map.of("id", 1, "time", odt)));
        Configuration withListener = Configuration.defaultConfiguration()
                .setEvaluationListeners(f -> EvaluationListener.EvaluationContinuation.CONTINUE);

        List<Integer> fastOdtNe = JsonPath.read(odtDoc, "$.items[?(@.time != '1999-01-01T00:00:00Z')].id");
        List<Integer> standardOdtNe = JsonPath.using(withListener).parse(odtDoc)
                .read("$.items[?(@.time != '1999-01-01T00:00:00Z')].id");
        assertThat(fastOdtNe).isEqualTo(standardOdtNe);
    }

    @Test
    public void jakarta_json_provider_preserves_scalar_json_values_and_functions() {
        Configuration jakartaCfg = Configuration.builder()
                .jsonProvider(new JakartaJsonProvider())
                .mappingProvider(new JakartaMappingProvider())
                .build();

        assertThat(JsonPath.using(jakartaCfg).parse("null").jsonString()).isEqualTo("null");
        assertThat(JsonPath.using(jakartaCfg).parse("\"hello\"").jsonString()).isEqualTo("\"hello\"");
        assertThat(JsonPath.using(jakartaCfg).parse("42").jsonString()).isEqualTo("42");
        assertThat((Integer) JsonPath.using(jakartaCfg).parse("{\"nums\":[10,20,30]}").read("$.nums.index(1)"))
                .isEqualTo(20);
    }

    private static final class CustomFraction extends Number {
        final int num = 1;
        final int den = 2;
        @Override public int intValue() { return 0; }
        @Override public long longValue() { return 0L; }
        @Override public float floatValue() { return 0.5f; }
        @Override public double doubleValue() { return 0.5d; }
        @Override public String toString() { return "1/2"; }
    }

    @Test
    public void default_gson_provider_delegates_custom_number_subclasses_to_gson_adapters() {
        Configuration gsonCfg = Configuration.builder()
                .jsonProvider(new GsonJsonProvider())
                .mappingProvider(new GsonMappingProvider())
                .build();
        Object gsonDoc = gsonCfg.jsonProvider().parse("{\"f\":null,\"a\":null}");
        JsonPath.using(gsonCfg).parse(gsonDoc)
                .set("$.f", new CustomFraction())
                .set("$.a", new AtomicInteger(42));
        assertThat(gsonCfg.jsonProvider().toJson(gsonDoc)).isEqualTo("{\"f\":{\"num\":1,\"den\":2},\"a\":42}");
    }

    @Test
    public void limit_listener_and_function_registry_fallback_behave_correctly() {
        List<Map<String, Object>> bigList = new ArrayList<>(5_000);
        for (int i = 0; i < 5_000; i++) {
            bigList.add(i == 0 ? Map.of("id", 0, "rare", "yes") : Map.of("id", i));
        }
        Map<String, Object> bigDoc = Map.of("items", bigList);

        List<Integer> limited = JsonPath.parse(bigDoc).limit(1).read("$.items[*].id");
        assertThat(limited).containsExactly(0);

        List<String> sparse = JsonPath.parse(bigDoc).read("$.items[*].rare");
        assertThat(sparse).containsExactly("yes");

        assertThatThrownBy(() -> JsonPath.read("{}", "$.nonExistentFunc()"))
                .isInstanceOf(InvalidPathException.class)
                .hasMessage("Function with name: nonExistentFunc does not exist.");
    }
}

