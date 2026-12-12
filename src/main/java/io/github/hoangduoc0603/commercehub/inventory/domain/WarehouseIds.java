package io.github.hoangduoc0603.commercehub.inventory.domain;

import java.util.UUID;

import com.fasterxml.uuid.Generators;

// Warehouse mặc định của Workspace (BR-17): v5(workspaceId, "default-warehouse"), namespace là ID của Workspace
// (ADR-0009, mục "Quy tắc tính"). Đổi ở đây là đổi mọi ID: không đổi.
public final class WarehouseIds {

    private WarehouseIds() {
    }

    public static UUID defaultWarehouse(UUID workspaceId) {
        return Generators.nameBasedGenerator(workspaceId).generate("default-warehouse");
    }
}
