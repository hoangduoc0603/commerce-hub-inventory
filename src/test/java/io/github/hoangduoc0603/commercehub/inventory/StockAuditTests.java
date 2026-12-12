package io.github.hoangduoc0603.commercehub.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StockAudit.Violation;
import org.junit.jupiter.api.Test;

// Case 3: kiểm bất biến BR-29. Seam: cổng StockAudit.
class StockAuditTests extends InventoryTestSupport {

    @Test
    void BR29_reportsNothingWhenBalancesMatchTheLedger() {
        UUID shirt = sku();
        setOnHand(shirt, 0, 3);
        placeOrder(shirt, 5);
        placeOrder(sku(), 1);

        assertThat(violations()).isEmpty();
    }

    @Test
    void BR29_reportsAnItemWhoseOnHandWasChangedByHand() {
        UUID shirt = sku();
        setOnHand(shirt, 0, 3);
        setOnHand(sku(), 0, 8);
        db.tamperOnHand(shirt, 2);

        assertThat(violations()).singleElement().satisfies(violation -> {
            assertThat(violation.masterSkuId()).isEqualTo(shirt);
            assertThat(violation.onHand()).isEqualTo(5);
            assertThat(violation.ledgerOnHand()).isEqualTo(3);
        });
    }

    @Test
    void BR29_reportsAnItemWhoseReservationsDoNotAddUp() {
        UUID shirt = sku();
        TestOrder order = placeOrder(shirt, 2);
        db.tamperReservation(order.id, 1);

        assertThat(violations()).singleElement().satisfies(violation -> {
            assertThat(violation.reserved()).isEqualTo(2);
            assertThat(violation.ledgerReserved()).isEqualTo(2);
            assertThat(violation.openReservations()).isEqualTo(3);
        });
    }

    // Vừa ghi liên tục vừa kiểm: không được báo động giả.
    @Test
    void BR29_auditUnderLoadNeverRaisesAFalseAlarm() throws Exception {
        UUID shirt = sku();
        setOnHand(shirt, 0, 100);
        AtomicBoolean writing = new AtomicBoolean(true);
        Runnable writer = () -> {
            try {
                for (int i = 0; i < 150; i++) {
                    TestOrder order = placeOrder(shirt, 1);
                    apply(demand(order, 2, want(0, shirt, 2)));
                    adjust(shirt, 1);
                }
            } finally {
                writing.set(false);
            }
        };
        Runnable auditor = () -> {
            int audits = 0;
            while (writing.get()) {
                List<Violation> found = violations();
                assertThat(found).as("audit %d", audits++).isEmpty();
            }
            assertThat(audits).isGreaterThan(5);
        };

        raceWithoutFailure(writer, auditor);
    }
}
