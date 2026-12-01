package com.example.aep.adapter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.example.aep.core.Json.map;

/** Shared capture logic: copy the raw evidence and insist on the required fields. */
abstract class BaseAdapter implements ProtocolAdapter {
    protected abstract List<String> required();

    @Override public String displayName() { return protocol(); }
    @Override public String sourceKey() { return protocol(); }

    @Override
    public Map<String, Object> capture(CaptureContext ctx) {
        Object raw = ctx.observed().get(sourceKey());
        if (raw == null) return null;
        var wrapper = new LinkedHashMap<>(map(raw));
        for (String f : required())
            if (wrapper.get(f) == null) throw new IllegalArgumentException(protocol() + " capture: missing field " + f);
        return wrapper;
    }
}
