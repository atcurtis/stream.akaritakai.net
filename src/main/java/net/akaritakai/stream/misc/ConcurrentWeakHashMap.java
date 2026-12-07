package net.akaritakai.stream.misc;

import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Function;

public class ConcurrentWeakHashMap<K, V> extends AbstractMap<K, V> implements ConcurrentMap<K, V> {

    private final ReferenceQueue<Object> _referenceQueue = new ReferenceQueue<>();
    private final ConcurrentMap<KeyRef, V> _map = new ConcurrentHashMap<>();
    private transient Set<Entry<K, V>> _entrySet;

    static class KeyRef extends WeakReference<Object> {

        private final int hashCode;

        public KeyRef(Object referent, ReferenceQueue<Object> q) {
            super(referent, q);
            hashCode = referent.hashCode();
        }

        public KeyRef(Object referent) {
            super(referent);
            hashCode = referent.hashCode();
        }

        @Override
        public int hashCode() {
            return hashCode;
        }

        @Override
        public boolean equals(Object obj) {
            return this == obj || obj.getClass() == getClass() && hashCode == ((KeyRef) obj).hashCode
                    && isEnqueued() == ((KeyRef) obj).isEnqueued() && get() == ((KeyRef) obj).get();
        }
    }

    protected K keyClone(K key) {
        return key;
    }

    @Override
    public Set<Entry<K, V>> entrySet() {
        if (_entrySet == null) {
            _entrySet = new AbstractSet<>() {
                @Override
                public Iterator<Entry<K, V>> iterator() {
                    return new Iterator<>() {

                        final Iterator<Entry<KeyRef, V>> it = _map.entrySet().iterator();
                        Entry<K, V> current;

                        @Override
                        public boolean hasNext() {
                            if (current != null) {
                                return true;
                            }
                            while (it.hasNext()) {
                                Entry<KeyRef, V> entry = it.next();
                                if (entry.getKey().isEnqueued()) {
                                    continue;
                                }
                                K key = (K) entry.getKey().get();
                                if (key == null) {
                                    continue;
                                }
                                current = new Entry<>() {
                                    @Override
                                    public K getKey() {
                                        return key;
                                    }

                                    @Override
                                    public V getValue() {
                                        return entry.getValue();
                                    }

                                    @Override
                                    public V setValue(V value) {
                                        return entry.setValue(value);
                                    }
                                    /**
                                     * Compares the specified object with this entry for equality.
                                     * Returns {@code true} if the given object is also a map entry and
                                     * the two entries represent the same mapping.  More formally, two
                                     * entries {@code e1} and {@code e2} represent the same mapping
                                     * if<pre>
                                     *   (e1.getKey()==null ?
                                     *    e2.getKey()==null :
                                     *    e1.getKey().equals(e2.getKey()))
                                     *   &amp;&amp;
                                     *   (e1.getValue()==null ?
                                     *    e2.getValue()==null :
                                     *    e1.getValue().equals(e2.getValue()))</pre>
                                     * This ensures that the {@code equals} method works properly across
                                     * different implementations of the {@code Map.Entry} interface.
                                     *
                                     * @param o object to be compared for equality with this map entry
                                     * @return {@code true} if the specified object is equal to this map
                                     *         entry
                                     * @see    #hashCode
                                     */
                                    public boolean equals(Object o) {
                                        if (!(o instanceof Map.Entry))
                                            return false;
                                        Map.Entry<?,?> e = (Map.Entry<?,?>)o;
                                        return Objects.equals(key, e.getKey()) && Objects.equals(getValue(), e.getValue());
                                    }

                                    /**
                                     * Returns the hash code value for this map entry.  The hash code
                                     * of a map entry {@code e} is defined to be: <pre>
                                     *   (e.getKey()==null   ? 0 : e.getKey().hashCode()) ^
                                     *   (e.getValue()==null ? 0 : e.getValue().hashCode())</pre>
                                     * This ensures that {@code e1.equals(e2)} implies that
                                     * {@code e1.hashCode()==e2.hashCode()} for any two Entries
                                     * {@code e1} and {@code e2}, as required by the general
                                     * contract of {@link Object#hashCode}.
                                     *
                                     * @return the hash code value for this map entry
                                     * @see    #equals
                                     */
                                    public int hashCode() {
                                        V value = getValue();
                                        return (key   == null ? 0 :   key.hashCode()) ^
                                                (value == null ? 0 : value.hashCode());
                                    }

                                    /**
                                     * Returns a String representation of this map entry.  This
                                     * implementation returns the string representation of this
                                     * entry's key followed by the equals character ("{@code =}")
                                     * followed by the string representation of this entry's value.
                                     *
                                     * @return a String representation of this map entry
                                     */
                                    public String toString() {
                                        return key + "=" + getValue();
                                    }
                                };
                                return true;
                            }
                            return false;
                        }

                        @Override
                        public Entry<K, V> next() {
                            if (current == null && !hasNext()) {
                                throw new NoSuchElementException();
                            }
                            Entry<K, V> entry = current;
                            current = null;
                            return entry;
                        }

                        @Override
                        public void remove() {
                            if (current != null) {
                                throw new UnsupportedOperationException();
                            }
                            it.remove();
                        }
                    };
                }

                @Override
                public int size() {
                    Reference<?> ent;
                    while ((ent = _referenceQueue.poll()) != null) {
                        _map.remove(ent);
                    }
                    return _map.size();
                }
            };
        }
        return _entrySet;
    }

    @Override
    public V getOrDefault(Object key, V defaultValue) {
        return _map.getOrDefault(new KeyRef(key), defaultValue);
    }

    @Override
    public V putIfAbsent(K key, V newValue) {
        return _map.putIfAbsent(new KeyRef(key, _referenceQueue), newValue);
    }

    @Override
    public void forEach(BiConsumer<? super K, ? super V> action) {
        _entrySet.forEach(entry -> action.accept(entry.getKey(), entry.getValue()));
    }

    @Override
    public boolean remove(Object key, Object value) {
        return _map.remove(new KeyRef(key), value);
    }

    @Override
    public V replace(K key, V newValue) {
        return _map.replace(new KeyRef(key), newValue);
    }
    @Override
    public boolean replace(K key, V oldValue, V newValue) {
        return _map.replace(new KeyRef(key), oldValue, newValue);
    }

    @Override
    public void replaceAll(BiFunction<? super K, ? super V, ? extends V> function) {
        _map.replaceAll(((keyRef, v) -> {
            if (keyRef.isEnqueued()) {
                return v;
            }
            K key = (K) keyRef.get();
            if (key == null) {
                return v;
            }
            return function.apply(keyClone(key), v);
        }));
    }

    @Override
    public V computeIfAbsent(K key, Function<? super K, ? extends V> mappingFunction) {
        return _map.computeIfAbsent(new KeyRef(key, _referenceQueue), keyRef -> mappingFunction.apply(keyClone((K) keyRef.get())));
    }

    @Override
    public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        return _map.computeIfPresent(new KeyRef(key), (keyRef, v) -> {
            if (keyRef.isEnqueued()) {
                return v;
            }
            @SuppressWarnings("unchecked") K k = (K) keyRef.get();
            if (k == null) {
                return v;
            }
            return remappingFunction.apply(keyClone(k), v);
        });
    }

    @Override
    public V compute(K key, BiFunction<? super K, ? super V, ? extends V> remappingFunction) {
        //noinspection unchecked
        return _map.compute(new KeyRef(key, _referenceQueue), (keyRef, v) ->
                remappingFunction.apply(keyClone((K) keyRef.get()), v));
    }

    @Override
    public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remappingFunction) {
        return _map.merge(new KeyRef(key, _referenceQueue), value, remappingFunction);
    }
}
