package io.hyperfoil.tools.jjq.quarkus.client;

import com.fasterxml.jackson.annotation.JsonAnySetter;

public final class ShellsTable extends SymbolTable<int[]> {
    public ShellsTable() {
        super(new int[2][]);
    }

    @JsonAnySetter
    public void put(String symbol, int[] value) {
        append(symbol, value);
    }
}
