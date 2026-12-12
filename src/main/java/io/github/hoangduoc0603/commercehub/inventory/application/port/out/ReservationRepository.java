package io.github.hoangduoc0603.commercehub.inventory.application.port.out;

import java.util.List;
import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.domain.Reservation;

// CRUD thường, không khóa gì. Cần khóa hoặc truy vấn khác thì thêm method.
public interface ReservationRepository {

    List<Reservation> findOpenByOrder(UUID workspaceId, UUID orderId);

    // Thêm một Reservation Open.
    void open(Reservation reservation);

    void changeQuantity(UUID workspaceId, UUID reservationId, int quantity);

    // Open → Released. Giữ nguyên quantity để đọc lại lịch sử.
    void release(UUID workspaceId, UUID reservationId);
}
