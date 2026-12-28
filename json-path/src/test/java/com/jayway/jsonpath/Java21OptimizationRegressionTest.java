package com.jayway.jsonpath;

import com.jayway.jsonpath.spi.cache.LRUCache;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
}
