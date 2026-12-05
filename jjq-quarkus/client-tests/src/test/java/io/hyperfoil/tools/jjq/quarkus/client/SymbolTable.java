package io.hyperfoil.tools.jjq.quarkus.client;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonAnyGetter;

public abstract class SymbolTable<V> {
    private String[] symbols = new String[2];
    private V[] values;
    private int size;

    protected SymbolTable(V[] values) {
        this.values = values;
    }

    protected final void append(String symbol, V value) {
        if (size == symbols.length) {
            symbols = Arrays.copyOf(symbols, size * 2);
            values = Arrays.copyOf(values, size * 2);
        }
        symbols[size] = symbol;
        values[size++] = value;
    }

    public final V get(String symbol) {
        for (int i = size - 1; i >= 0; i--) {
            if (symbols[i].equals(symbol)) {
                return values[i];
            }
        }
        return null;
    }

    @JsonAnyGetter
    public final Map<String, V> entries() {
        Map<String, V> entries = new LinkedHashMap<>();
        for (int i = 0; i < size; i++) {
            entries.put(symbols[i], values[i]);
        }
        return entries;
    }
}
