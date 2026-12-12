package io.github.hoangduoc0603.commercehub.inventory.adapter.out.persistence;

import java.util.List;
import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.application.port.out.ReservationRepository;
import io.github.hoangduoc0603.commercehub.inventory.domain.Reservation;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class JdbcReservationRepository implements ReservationRepository {

    private final JdbcClient jdbc;

    JdbcReservationRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Reservation> findOpenByOrder(UUID workspaceId, UUID orderId) {
        return jdbc.sql("""
                        select id, workspace_id, order_id, order_line_id, master_sku_id, warehouse_id, quantity
                        from reservation
                        where workspace_id = ? and order_id = ? and status = 'Open'""")
                .param(workspaceId)
                .param(orderId)
                .query(Reservation.class)
                .list();
    }

    @Override
    public void open(Reservation reservation) {
        jdbc.sql("""
                        insert into reservation (id, workspace_id, order_id, order_line_id, master_sku_id, warehouse_id,
                                                 quantity, status)
                        values (:id, :workspaceId, :orderId, :orderLineId, :masterSkuId, :warehouseId, :quantity,
                                'Open')""")
                .paramSource(reservation)
                .update();
    }

    @Override
    public void changeQuantity(UUID workspaceId, UUID reservationId, int quantity) {
        jdbc.sql("""
                        update reservation set quantity = ?, updated_at = now()
                        where workspace_id = ? and id = ? and status = 'Open'""")
                .param(quantity)
                .param(workspaceId)
                .param(reservationId)
                .update();
    }

    @Override
    public void release(UUID workspaceId, UUID reservationId) {
        jdbc.sql("""
                        update reservation set status = 'Released', updated_at = now()
                        where workspace_id = ? and id = ? and status = 'Open'""")
                .param(workspaceId)
                .param(reservationId)
                .update();
    }
}
