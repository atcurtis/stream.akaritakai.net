package net.akaritakai.stream.misc;

import java.util.AbstractMap;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

public class WeakStringKeyCache<V> extends AbstractMap<String, V> implements ConcurrentMap<String, V> {

    private final WeakHashMap<String, V> _global = new WeakHashMap<>();
    private final ThreadLocal<WeakHashMap<String, V>> _local = ThreadLocal.withInitial(WeakHashMap::new);

    @Override
    public Set<Entry<String, V>> entrySet() {
        return _local.get().entrySet();
    }

    @Override
    public V getOrDefault(Object key, V defaultValue) {
        V value = _local.get().get(key);
        if (value == null && key instanceof String) {
            value = _local.get().compute(key.toString(), (localKey, lv) -> {
                synchronized (_global) {
                    return _global.getOrDefault(localKey, defaultValue);
                }
            });
        }
        return value;
    }

    @Override
    public void forEach(BiConsumer<? super String, ? super V> action) {
        _local.get().forEach(action);
    }

    @Override
    public boolean remove(Object key, Object value) {
        throw new UnsupportedOperationException();
    }

    @Override
    public V replace(String key, V value) {
        return _local.get().replace(key, value);
    }

    @Override
    public boolean replace(String key, V oldValue, V newValue) {
        return _local.get().replace(key, oldValue, newValue);
    }

    @Override
    public void replaceAll(BiFunction<? super String, ? super V, ? extends V> function) {
        _local.get().replaceAll(function);
    }

    @Override
    public V computeIfAbsent(String key, Function<? super String, ? extends V> mappingFunction) {
        return _local.get().computeIfAbsent(key, localKey -> {
            synchronized (_global) {
                //noinspection StringOperationCanBeSimplified
                return _global.computeIfAbsent(localKey, k -> mappingFunction.apply(new String(k)));
            }
        });
    }

    @Override
    public V computeIfPresent(String key, BiFunction<? super String, ? super V, ? extends V> remappingFunction) {
        return _local.get().compute(key, (localKey, value) -> {
            synchronized (_global) {
                return _global.computeIfPresent(localKey, (k, v) -> remappingFunction.apply(new String(k), v));
            }
        });
    }

    @Override
    public V compute(String key, BiFunction<? super String, ? super V, ? extends V> remappingFunction) {
        return _local.get().compute(key, (localKey, value) -> {
            synchronized (_global) {
                return _global.compute(localKey, (k, v) -> remappingFunction.apply(new String(k), v));
            }
        });
    }

    @Override
    public V merge(String key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
        return _local.get().compute(key, (localKey, lv) -> {
            synchronized (_global) {
                return _global.merge(localKey, value, remappingFunction);
            }
        });
    }

    @Override
    public V putIfAbsent(String key, V value) {
        return _local.get().compute(key, (localKey, lv) -> {
            synchronized (_global) {
                return _global.putIfAbsent(localKey, value);
            }
        });
    }
}
