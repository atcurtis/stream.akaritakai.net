package net.akaritakai.stream.handler.quartz;

import org.quartz.JobDataMap;

import java.util.*;

public class JobDataMapAdaptor extends AbstractMap<String, String> {

    final Map<String, Object> map;
    transient Set<Entry<String, String>> entrySet;

    public JobDataMapAdaptor(JobDataMap jobDataMap) {
        this.map = Objects.requireNonNull(jobDataMap).getWrappedMap();
    }

    @Override
    public boolean containsKey(Object key) {
        return map.containsKey(key);
    }

    @Override
    public Set<String> keySet() {
        return map.keySet();
    }

    @Override
    public Set<Entry<String, String>> entrySet() {
        if (entrySet == null) {
            entrySet = new AbstractSet<>() {
                @Override
                public Iterator<Entry<String, String>> iterator() {
                    return new Iterator<>() {
                        final Iterator<Entry<String, Object>> it = map.entrySet().iterator();

                        @Override
                        public boolean hasNext() {
                            return it.hasNext();
                        }

                        @Override
                        public Entry<String, String> next() {
                            Entry<String, Object> entry = it.next();
                            return new SimpleImmutableEntry<>(entry.getKey(), String.valueOf(entry.getValue()));
                        }
                    };
                }

                @Override
                public int size() {
                    return map.size();
                }
            };
        }
        return entrySet;
    }
}
