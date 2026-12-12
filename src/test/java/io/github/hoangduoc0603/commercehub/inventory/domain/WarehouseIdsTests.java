package io.github.hoangduoc0603.commercehub.inventory.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class WarehouseIdsTests {

    // Cặp mẫu của ADR-0009, kiểm chéo bằng uuid.uuid5 của Python.
    @Test
    void BR17_defaultWarehouseIdMatchesAdr0009Sample() {
        assertThat(WarehouseIds.defaultWarehouse(UUID.fromString("019b0a5e-7c00-7000-8000-0000000000aa")))
                .isEqualTo(UUID.fromString("9d843895-401a-56eb-8c9f-b9a76730a9e0"));
    }
}
