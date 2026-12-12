package io.github.hoangduoc0603.commercehub.inventory.adapter.out.persistence;

import io.github.hoangduoc0603.commercehub.inventory.application.port.out.LedgerRepository;
import io.github.hoangduoc0603.commercehub.inventory.domain.LedgerEntry;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcLedgerRepository implements LedgerRepository {

    private final JdbcClient jdbc;

    JdbcLedgerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void append(LedgerEntry entry) {
        jdbc.sql("""
                        insert into ledger_entry (workspace_id, master_sku_id, warehouse_id, type, on_hand_delta,
                                                  reserved_delta, order_id, order_line_id, reason, actor_id,
                                                  caused_oversell)
                        values (:workspaceId, :masterSkuId, :warehouseId, :type, :onHandDelta,
                                :reservedDelta, :orderId, :orderLineId, :reason, :actorId, :causedOversell)""")
                .param("workspaceId", entry.workspaceId())
                .param("masterSkuId", entry.masterSkuId())
                .param("warehouseId", entry.warehouseId())
                .param("type", entry.type().name())
                .param("onHandDelta", entry.onHandDelta())
                .param("reservedDelta", entry.reservedDelta())
                .param("orderId", entry.orderId())
                .param("orderLineId", entry.orderLineId())
                .param("reason", entry.reason() == null ? null : entry.reason().name())
                .param("actorId", entry.actorId())
                .param("causedOversell", entry.causedOversell())
                .update();
    }
}
