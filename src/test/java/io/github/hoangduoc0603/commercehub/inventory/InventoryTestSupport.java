package io.github.hoangduoc0603.commercehub.inventory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import io.github.hoangduoc0603.commercehub.inventory.application.CurrentWorkspace;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.OrderStockDemandChanged;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.OrderStockDemandChanged.Line;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StockAudit;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StockDeclarations;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StockDemands;
import io.github.hoangduoc0603.commercehub.inventory.domain.StockReason;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

// Mọi test của case 3 dùng chung một context (một bộ container). Mỗi test có Workspace, SKU và Order riêng nên không
// phải dọn dữ liệu.
@SpringBootTest
@Import(TestcontainersConfiguration.class)
abstract class InventoryTestSupport {

    static final UUID ACTOR = UUID.randomUUID();

    @Autowired
    InventoryDb db;

    @Autowired
    StockDemands demands;

    @Autowired
    StockDeclarations declarations;

    @Autowired
    StockAudit audit;

    UUID workspaceId;

    @BeforeEach
    void newWorkspace() {
        workspaceId = UUID.randomUUID();
    }

    // Một Order trong test: giữ orderId và orderLineId cố định qua các version.
    static final class TestOrder {
        final UUID id = UUID.randomUUID();
        private final List<UUID> lineIds = new ArrayList<>();

        UUID lineId(int index) {
            while (lineIds.size() <= index) {
                lineIds.add(UUID.randomUUID());
            }
            return lineIds.get(index);
        }
    }

    // Nhu cầu của dòng thứ index. sku null: dòng chưa ghép.
    record Want(int index, UUID sku, int quantity) {
    }

    static Want want(int index, UUID sku, int quantity) {
        return new Want(index, sku, quantity);
    }

    static UUID sku() {
        return UUID.randomUUID();
    }

    OrderStockDemandChanged demand(TestOrder order, long version, Want... wants) {
        List<Line> lines = new ArrayList<>();
        for (Want want : wants) {
            lines.add(new Line(order.lineId(want.index()), want.sku(), want.quantity()));
        }
        return new OrderStockDemandChanged(workspaceId, order.id, version, List.copyOf(lines));
    }

    void apply(OrderStockDemandChanged event) {
        CurrentWorkspace.callIn(event.workspaceId(), () -> {
            demands.apply(event);
            return null;
        });
    }

    // Order mới với một dòng, version 1.
    TestOrder placeOrder(UUID sku, int quantity) {
        TestOrder order = new TestOrder();
        apply(demand(order, 1, want(0, sku, quantity)));
        return order;
    }

    void setOnHand(UUID sku, int expected, int onHand) {
        CurrentWorkspace.callIn(workspaceId, () -> {
            declarations.setOnHand(sku, expected, onHand, StockReason.STOCKTAKE, ACTOR);
            return null;
        });
    }

    void adjust(UUID sku, int delta) {
        CurrentWorkspace.callIn(workspaceId, () -> {
            declarations.adjust(sku, delta, StockReason.RECEIPT, ACTOR);
            return null;
        });
    }

    List<StockAudit.Violation> violations() {
        return CurrentWorkspace.callIn(workspaceId, () -> audit.findViolations());
    }

    // Chạy mọi việc cùng lúc, mỗi việc một luồng, xuất phát cùng một vạch. Trả về lỗi của từng việc (null là không lỗi).
    static List<Throwable> race(List<? extends Runnable> works) throws InterruptedException {
        CyclicBarrier start = new CyclicBarrier(works.size());
        try (ExecutorService pool = Executors.newFixedThreadPool(works.size())) {
            List<Future<?>> futures = new ArrayList<>();
            for (Runnable work : works) {
                futures.add(pool.submit(() -> {
                    start.await();
                    work.run();
                    return null;
                }));
            }
            List<Throwable> failures = new ArrayList<>();
            for (Future<?> future : futures) {
                try {
                    future.get();
                    failures.add(null);
                } catch (ExecutionException e) {
                    failures.add(e.getCause());
                }
            }
            return failures;
        }
    }

    // Như race, nhưng không việc nào được lỗi.
    static void raceWithoutFailure(Runnable... works) throws InterruptedException {
        for (Throwable failure : race(List.of(works))) {
            if (failure != null) {
                throw new AssertionError("A concurrent operation failed", failure);
            }
        }
    }
}
