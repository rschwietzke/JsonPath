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
package com.jayway.jsonpath.spi.cache;

import com.jayway.jsonpath.JsonPath;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * O(1) thread-safe LRU cache backed by a {@link ConcurrentHashMap} and an intrusive doubly-linked list.
 * Reads perform a lock-free map lookup and non-blocking {@code tryLock()} recency promotion to eliminate
 * O(N) linked-list scans, per-hit node allocations, and lock convoys under concurrency.
 */
public class LRUCache implements Cache {

    private static final class Entry {
        final String key;
        volatile JsonPath value;
        Entry prev;
        Entry next;
        boolean linked;

        Entry(String key, JsonPath value) {
            this.key = key;
            this.value = value;
        }
    }

    private final ReentrantLock lock = new ReentrantLock();
    private final ConcurrentHashMap<String, Entry> map;
    private final int limit;

    private volatile Entry head;
    private Entry tail;

    public LRUCache(int limit) {
        this.limit = limit;
        int initialCapacity = Math.min(Math.max(limit, 16), 256);
        this.map = new ConcurrentHashMap<>(initialCapacity);
    }

    @Override
    public void put(String key, JsonPath value) {
        Objects.requireNonNull(key, "key can not be null");
        Objects.requireNonNull(value, "value can not be null");
        if (limit <= 0) {
            return;
        }
        lock.lock();
        try {
            Entry existing = map.get(key);
            if (existing != null) {
                existing.value = value;
                if (existing != head) {
                    moveToHeadLocked(existing);
                }
                return;
            }
            Entry entry = new Entry(key, value);
            map.put(key, entry);
            addFirstLocked(entry);
            while (map.size() > limit && tail != null) {
                Entry evicted = tail;
                unlinkLocked(evicted);
                map.remove(evicted.key, evicted);
            }
        } finally {
            lock.unlock();
        }
    }

    @Override
    public JsonPath get(String key) {
        Entry entry = map.get(key);
        if (entry == null) {
            return null;
        }
        JsonPath result = entry.value;
        if (head != entry && lock.tryLock()) {
            try {
                if (entry.linked && head != entry) {
                    moveToHeadLocked(entry);
                }
            } finally {
                lock.unlock();
            }
        }
        return result;
    }

    public JsonPath getSilent(String key) {
        Entry entry = map.get(key);
        return entry != null ? entry.value : null;
    }

    public void remove(String key) {
        lock.lock();
        try {
            Entry removed = map.remove(key);
            if (removed != null && removed.linked) {
                unlinkLocked(removed);
            }
        } finally {
            lock.unlock();
        }
    }

    public int size() {
        return map.size();
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append('{');
        boolean first = true;
        for (var e : map.entrySet()) {
            if (!first) {
                sb.append(", ");
            }
            first = false;
            sb.append(e.getKey()).append('=').append(e.getValue().value);
        }
        sb.append('}');
        return sb.toString();
    }

    private void addFirstLocked(Entry entry) {
        entry.prev = null;
        entry.next = head;
        if (head != null) {
            head.prev = entry;
        } else {
            tail = entry;
        }
        head = entry;
        entry.linked = true;
    }

    private void unlinkLocked(Entry entry) {
        Entry p = entry.prev;
        Entry n = entry.next;
        if (p != null) {
            p.next = n;
        } else {
            head = n;
        }
        if (n != null) {
            n.prev = p;
        } else {
            tail = p;
        }
        entry.prev = null;
        entry.next = null;
        entry.linked = false;
    }

    private void moveToHeadLocked(Entry entry) {
        Entry p = entry.prev;
        if (p == null) {
            return;
        }
        Entry n = entry.next;
        p.next = n;
        if (n != null) {
            n.prev = p;
        } else {
            tail = p;
        }
        entry.prev = null;
        entry.next = head;
        if (head != null) {
            head.prev = entry;
        }
        head = entry;
    }
}