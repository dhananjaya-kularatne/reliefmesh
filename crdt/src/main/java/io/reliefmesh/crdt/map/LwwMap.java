package io.reliefmesh.crdt.map;

import io.reliefmesh.crdt.Crdt;
import io.reliefmesh.crdt.clock.HlcTimestamp;
import io.reliefmesh.crdt.register.LwwRegister;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A map where each key is its own last-writer-wins register, such as the fields of a shelter
 * record: name, phone number, capacity.
 *
 * <p>Because each field merges on its own, changes to different fields made at the same time
 * are all kept. Only two changes to the same field compete, and the later timestamp wins.
 *
 * <p>Removing a field writes a timestamped tombstone, an empty value, instead of deleting the
 * entry. Otherwise a replica that had not seen the removal would bring the old value back on
 * the next merge. A put and a remove of the same field compete like any two writes. Tombstones
 * are kept until garbage collection, which needs agreement between replicas and is handled
 * separately.
 *
 * <p>Immutable: changes return a new map.
 *
 * @param <K> the type of the keys
 * @param <V> the type of the values
 */
public record LwwMap<K, V>(Map<K, LwwRegister<Optional<V>>> fields) implements Crdt<LwwMap<K, V>> {

    public LwwMap {
        Objects.requireNonNull(fields, "fields");
        Map<K, LwwRegister<Optional<V>>> copy = new HashMap<>();
        fields.forEach((key, register) -> copy.put(
                Objects.requireNonNull(key, "key"), Objects.requireNonNull(register, "register")));
        fields = Map.copyOf(copy);
    }

    /** Returns a map with no fields. */
    public static <K, V> LwwMap<K, V> empty() {
        return new LwwMap<>(Map.of());
    }

    /** Returns the value of {@code key}, or empty if it was never set or was removed. */
    public Optional<V> get(K key) {
        LwwRegister<Optional<V>> register = fields.get(Objects.requireNonNull(key, "key"));
        return register == null ? Optional.empty() : register.value();
    }

    /** Returns the keys that currently have a value. */
    public Set<K> keys() {
        Set<K> keys = new HashSet<>();
        fields.forEach((key, register) -> {
            if (register.value().isPresent()) {
                keys.add(key);
            }
        });
        return Set.copyOf(keys);
    }

    /** Returns the current values, without removed fields. */
    public Map<K, V> asMap() {
        Map<K, V> values = new HashMap<>();
        fields.forEach((key, register) -> register.value().ifPresent(value -> values.put(key, value)));
        return Map.copyOf(values);
    }

    /** Returns only the change that setting {@code key} to {@code value} at {@code timestamp} makes. */
    public LwwMap<K, V> putDelta(K key, V value, HlcTimestamp timestamp) {
        Objects.requireNonNull(value, "value");
        return new LwwMap<>(Map.of(key, LwwRegister.of(Optional.of(value), timestamp)));
    }

    /** Returns only the change that removing {@code key} at {@code timestamp} makes: a tombstone. */
    public LwwMap<K, V> removeDelta(K key, HlcTimestamp timestamp) {
        return new LwwMap<>(Map.of(key, LwwRegister.of(Optional.<V>empty(), timestamp)));
    }

    /** Returns this map with {@code key} set to {@code value}, unless a later write already exists. */
    public LwwMap<K, V> put(K key, V value, HlcTimestamp timestamp) {
        return merge(putDelta(key, value, timestamp));
    }

    /** Returns this map with {@code key} removed, unless a later write already exists. */
    public LwwMap<K, V> remove(K key, HlcTimestamp timestamp) {
        return merge(removeDelta(key, timestamp));
    }

    /** Merges field by field: each key keeps the later of the two writes. */
    @Override
    public LwwMap<K, V> merge(LwwMap<K, V> other) {
        Objects.requireNonNull(other, "other");
        Map<K, LwwRegister<Optional<V>>> merged = new HashMap<>(fields);
        other.fields.forEach((key, register) -> merged.merge(key, register, LwwRegister::merge));
        return new LwwMap<>(merged);
    }
}
