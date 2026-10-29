package com.devflow.common;

import java.util.UUID;

/** New record IDs: a short type prefix plus a random UUID, like "t-3f2c…". */
public final class Ids {

    private Ids() {
    }

    public static String newId(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }
}
