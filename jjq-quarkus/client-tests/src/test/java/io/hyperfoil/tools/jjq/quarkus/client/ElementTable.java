package io.hyperfoil.tools.jjq.quarkus.client;

import com.fasterxml.jackson.annotation.JsonAnySetter;

public final class ElementTable extends SymbolTable<Element> {
    public ElementTable() {
        super(new Element[2]);
    }

    @JsonAnySetter
    public void put(String symbol, Element value) {
        append(symbol, value);
    }
}
