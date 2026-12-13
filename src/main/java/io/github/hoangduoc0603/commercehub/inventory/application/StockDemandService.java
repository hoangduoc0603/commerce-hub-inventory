package io.github.hoangduoc0603.commercehub.inventory.application;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.application.port.in.OrderStockDemandChanged;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.OrderStockDemandChanged.Line;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StockDemands;
import io.github.hoangduoc0603.commercehub.inventory.application.port.out.IdGenerator;
import io.github.hoangduoc0603.commercehub.inventory.application.port.out.LedgerRepository;
import io.github.hoangduoc0603.commercehub.inventory.application.port.out.OrderInventoryStateRepository;
import io.github.hoangduoc0603.commercehub.inventory.application.port.out.ReservationRepository;
import io.github.hoangduoc0603.commercehub.inventory.application.port.out.StockItemRepository;
import io.github.hoangduoc0603.commercehub.inventory.domain.LedgerEntry;
import io.github.hoangduoc0603.commercehub.inventory.domain.LedgerEntryType;
import io.github.hoangduoc0603.commercehub.inventory.domain.Reservation;
import io.github.hoangduoc0603.commercehub.inventory.domain.StockItem;
import io.github.hoangduoc0603.commercehub.inventory.domain.WarehouseIds;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Case 3 (docs/cases/03-oversell-ledger.md). Đưa Reservation của một Order về đúng trạng thái đích trong event
// (F4.2a, F4.2b, BR-16, BR-18, BR-19, BR-20). Một transaction READ COMMITTED; thứ tự khóa (ADR-0007):
//   khóa tư vấn của Order → stock_item theo master_sku_id → order_inventory_state theo order_id.
@Service
class StockDemandService implements StockDemands {

    private final StockItemRepository stockItems;
    private final ReservationRepository reservations;
    private final LedgerRepository ledger;
    private final OrderInventoryStateRepository orderStates;
    private final IdGenerator ids;

    StockDemandService(StockItemRepository stockItems, ReservationRepository reservations, LedgerRepository ledger,
                       OrderInventoryStateRepository orderStates, IdGenerator ids) {
        this.stockItems = stockItems;
        this.reservations = reservations;
        this.ledger = ledger;
        this.orderStates = orderStates;
        this.ids = ids;
    }

    @Override
    @Transactional
    public void apply(OrderStockDemandChanged event) {
        UUID workspaceId = event.workspaceId();
        UUID orderId = event.orderId();
        UUID warehouseId = WarehouseIds.defaultWarehouse(workspaceId);

        // 1. Xếp hàng các event của cùng Order (hai consumer áp cùng event khi rebalance, hoặc hai version tới cùng lúc).
        //    Phải khóa TRƯỚC khi đọc version và Reservation mở: hai thứ này quyết định cần khóa SKU nào.
        orderStates.lockOrder(workspaceId, orderId);

        // 2. Version guard (BR-20): event cũ hoặc trùng thì bỏ qua. Không cần bảng inbox vì event mang trạng thái đích.
        if (event.orderVersion() <= orderStates.appliedVersion(workspaceId, orderId)) {
            return;
        }

        // 3. Nhu cầu đích theo dòng. Dòng chưa ghép (masterSkuId null) hoặc bằng 0 là không cần giữ gì.
        Map<UUID, Line> wanted = new HashMap<>();
        for (Line line : event.lines()) {
            if (line.masterSkuId() != null && line.quantity() > 0) {
                wanted.put(line.orderLineId(), line);
            }
        }
        Map<UUID, Reservation> open = new HashMap<>();
        for (Reservation reservation : reservations.findOpenByOrder(workspaceId, orderId)) {
            open.put(reservation.orderLineId(), reservation);
        }

        // 4. Khóa mọi SKU bị chạm: SKU đang giữ (có thể phải nhả) và SKU cần giữ. Khóa một lần, đúng thứ tự, không khóa
        //    dần theo thứ tự dòng của event (Order X [A, B] và Order Y [B, A] sẽ chờ vòng nhau).
        Set<UUID> skus = new HashSet<>();
        open.values().forEach(reservation -> skus.add(reservation.masterSkuId()));
        wanted.values().forEach(line -> skus.add(line.masterSkuId()));
        Map<UUID, StockItem> items = stockItems.lockAll(workspaceId, warehouseId, skus);

        // 5. Nhả trước, giữ sau, theo chênh lệch giữa đích và Reservation đang mở. Dòng ghép sang SKU khác = nhả hết SKU
        //    cũ rồi giữ mới SKU mới.
        boolean causedOversell = false;
        for (Reservation reservation : open.values()) {
            int target = quantityOn(wanted.get(reservation.orderLineId()), reservation.masterSkuId());
            if (target < reservation.quantity()) {
                if (target == 0) {
                    reservations.release(workspaceId, reservation.id());
                } else {
                    reservations.changeQuantity(workspaceId, reservation.id(), target);
                }
                reserve(event, items.get(reservation.masterSkuId()), reservation.orderLineId(),
                        target - reservation.quantity());
            }
        }
        for (Line line : wanted.values()) {
            Reservation reservation = open.get(line.orderLineId());
            int held = reservation != null && reservation.masterSkuId().equals(line.masterSkuId())
                    ? reservation.quantity() : 0;
            if (line.quantity() > held) {
                if (held == 0) {
                    reservations.open(new Reservation(ids.next(), workspaceId, orderId, line.orderLineId(),
                            line.masterSkuId(), warehouseId, line.quantity()));
                } else {
                    reservations.changeQuantity(workspaceId, reservation.id(), line.quantity());
                }
                // Luôn giữ, kể cả khi Available âm (BR-19): đơn đã bán trên sàn, không từ chối được.
                causedOversell |= reserve(event, items.get(line.masterSkuId()), line.orderLineId(),
                        line.quantity() - held);
            }
        }

        // 6. Ghi số dư, rồi trạng thái Order. Cả hai cùng transaction với Reservation và bút toán (ADR-0007).
        items.values().forEach(stockItems::save);
        orderStates.saveApplied(workspaceId, orderId, event.orderVersion(), causedOversell);

        // 7. Nhả tồn có thể làm Order KHÁC hết thiếu (Order này bị hủy chẳng hạn). Gọi sau khi đã ghi số dư.
        orderStates.clearShortIfCovered(workspaceId, skus, orderId);
    }

    // Số lượng dòng muốn giữ trên đúng SKU này; 0 nếu dòng không còn hoặc đã ghép sang SKU khác.
    private static int quantityOn(Line line, UUID masterSkuId) {
        return line != null && line.masterSkuId().equals(masterSkuId) ? line.quantity() : 0;
    }

    // Đổi reserved một lượng delta, kèm đúng một bút toán. Trả true nếu gây Oversell.
    private boolean reserve(OrderStockDemandChanged event, StockItem item, UUID orderLineId, int delta) {
        boolean oversell = item.changeReserved(delta);
        ledger.append(new LedgerEntry(event.workspaceId(), item.masterSkuId(), item.warehouseId(),
                delta > 0 ? LedgerEntryType.RESERVE : LedgerEntryType.RELEASE, 0, delta,
                event.orderId(), orderLineId, null, null, oversell));
        return oversell;
    }
}
