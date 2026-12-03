package com.alpha.core.config.api;

import java.io.Serializable;

public record DictItem(
    String dictType,
    String itemCode,
    String itemLabel,
    int sortOrder,
    boolean enabled
) implements Serializable {
}
