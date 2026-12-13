package io.github.hoangduoc0603.commercehub.inventory.application;

import java.util.List;
import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StaleOnHandException;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StockDeclarations;
import io.github.hoangduoc0603.commercehub.inventory.application.port.out.LedgerRepository;
import io.github.hoangduoc0603.commercehub.inventory.application.port.out.OrderInventoryStateRepository;
import io.github.hoangduoc0603.commercehub.inventory.application.port.out.StockItemRepository;
import io.github.hoangduoc0603.commercehub.inventory.domain.LedgerEntry;
import io.github.hoangduoc0603.commercehub.inventory.domain.LedgerEntryType;
import io.github.hoangduoc0603.commercehub.inventory.domain.StockItem;
import io.github.hoangduoc0603.commercehub.inventory.domain.StockReason;
import io.github.hoangduoc0603.commercehub.inventory.domain.WarehouseIds;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// Case 3. Khai báo và điều chỉnh On hand (F4.1b, BR-19, BR-21). Thứ tự khóa như StockDemandService, chỉ thiếu bước khóa
// tư vấn: stock_item → order_inventory_state.
@Service
class StockDeclarationService implements StockDeclarations {

    private final StockItemRepository stockItems;
    private final LedgerRepository ledger;
    private final OrderInventoryStateRepository orderStates;

    StockDeclarationService(StockItemRepository stockItems, LedgerRepository ledger,
                            OrderInventoryStateRepository orderStates) {
        this.stockItems = stockItems;
        this.ledger = ledger;
        this.orderStates = orderStates;
    }

    @Override
    @Transactional
    public void setOnHand(UUID masterSkuId, int expectedOnHand, int onHand, StockReason reason, UUID actorId) {
        StockItem item = lock(masterSkuId);
        // So SAU khi khóa. So trước khi khóa thì hai người cùng thấy khớp rồi cùng ghi: người sau đè người trước.
        if (item.onHand() != expectedOnHand) {
            throw new StaleOnHandException(item.onHand());
        }
        move(item, onHand - expectedOnHand, LedgerEntryType.DECLARE, reason, actorId);
    }

    @Override
    @Transactional
    public void adjust(UUID masterSkuId, int delta, StockReason reason, UUID actorId) {
        move(lock(masterSkuId), delta, LedgerEntryType.ADJUST, reason, actorId);
    }

    private StockItem lock(UUID masterSkuId) {
        UUID workspaceId = CurrentWorkspace.id();
        return stockItems.lockAll(workspaceId, WarehouseIds.defaultWarehouse(workspaceId), List.of(masterSkuId))
                .get(masterSkuId);
    }

    private void move(StockItem item, int delta, LedgerEntryType type, StockReason reason, UUID actorId) {
        boolean firstDeclaration = item.changeOnHand(delta);
        stockItems.save(item);
        ledger.append(new LedgerEntry(item.workspaceId(), item.masterSkuId(), item.warehouseId(), type, delta, 0,
                null, null, reason, actorId, false));

        if (firstDeclaration && item.isShort()) {
            // Lần đầu biết số thật mà đã thiếu: mọi Order đang giữ SKU này thành Short order. Oversell không tăng vì
            // không có lần giữ nào vừa xảy ra (BR-19, N5).
            orderStates.markShortHolding(item.workspaceId(), item.masterSkuId());
        } else {
            // Nhập bù có thể làm các Order đang thiếu hết thiếu.
            orderStates.clearShortIfCovered(item.workspaceId(), List.of(item.masterSkuId()), null);
        }
    }
}
