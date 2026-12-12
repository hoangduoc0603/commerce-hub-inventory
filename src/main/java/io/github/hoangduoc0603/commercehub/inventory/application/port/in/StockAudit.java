package io.github.hoangduoc0603.commercehub.inventory.application.port.in;

import java.util.List;
import java.util.UUID;

// Kiểm bất biến BR-29 cho Workspace hiện tại. Chỉ đọc, không tự sửa (ADR-0007). Job định kỳ và metric
// inventory_invariant_violations làm khi kết case.
public interface StockAudit {

    List<Violation> findViolations();

    // Một StockItem có số dư không khớp sổ cái, hoặc không khớp tổng Reservation đang mở.
    record Violation(UUID masterSkuId, UUID warehouseId, int onHand, int reserved,
                     long ledgerOnHand, long ledgerReserved, long openReservations) {
    }
}
