package io.github.hoangduoc0603.commercehub.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.InventoryDb.LedgerRow;
import io.github.hoangduoc0603.commercehub.inventory.InventoryDb.ReservationRow;
import org.junit.jupiter.api.Test;

// Case 3: giữ và nhả tồn theo trạng thái đích của Order, từng event một (chưa tranh chấp). Seam: cổng StockDemands.
class StockDemandTests extends InventoryTestSupport {

    @Test
    void BR18_firstDemandReservesEveryMappedLine() {
        UUID shirt = sku();
        UUID hat = sku();
        TestOrder order = new TestOrder();

        apply(demand(order, 1, want(0, shirt, 2), want(1, hat, 1), want(2, null, 5)));

        assertThat(db.openReservations(order.id))
                .extracting(ReservationRow::orderLineId, ReservationRow::masterSkuId, ReservationRow::quantity)
                .containsExactlyInAnyOrder(tuple(order.lineId(0), shirt, 2), tuple(order.lineId(1), hat, 1));
        assertThat(db.stock(shirt).orElseThrow().reserved()).isEqualTo(2);
        assertThat(db.stock(hat).orElseThrow().reserved()).isEqualTo(1);
        assertThat(db.ledger(shirt))
                .extracting(LedgerRow::type, LedgerRow::onHandDelta, LedgerRow::reservedDelta, LedgerRow::orderId)
                .containsExactly(tuple("RESERVE", 0, 2, order.id));
        assertThat(db.orderState(order.id).orElseThrow().orderVersion()).isEqualTo(1);
    }

    @Test
    void BR20_redeliveredDemandChangesNothing() {
        UUID shirt = sku();
        TestOrder order = new TestOrder();
        for (int i = 0; i < 5; i++) {
            apply(demand(order, 1, want(0, shirt, 2)));
        }

        assertThat(db.reservations(order.id)).hasSize(1);
        assertThat(db.stock(shirt).orElseThrow().reserved()).isEqualTo(2);
        assertThat(db.ledger(shirt)).hasSize(1);
    }

    @Test
    void BR20_olderDemandArrivingLateIsIgnored() {
        UUID shirt = sku();
        TestOrder order = new TestOrder();
        apply(demand(order, 3, want(0, shirt, 1)));
        apply(demand(order, 2, want(0, shirt, 4)));

        assertThat(db.stock(shirt).orElseThrow().reserved()).isEqualTo(1);
        assertThat(db.ledger(shirt)).hasSize(1);
        assertThat(db.orderState(order.id).orElseThrow().orderVersion()).isEqualTo(3);
    }

    @Test
    void F4_2b_partialCancelReleasesOnlyTheDifference() {
        UUID shirt = sku();
        TestOrder order = new TestOrder();
        apply(demand(order, 1, want(0, shirt, 5)));
        apply(demand(order, 2, want(0, shirt, 3)));

        assertThat(db.openReservations(order.id)).extracting(ReservationRow::quantity).containsExactly(3);
        assertThat(db.stock(shirt).orElseThrow().reserved()).isEqualTo(3);
        assertThat(db.ledger(shirt)).extracting(LedgerRow::type, LedgerRow::reservedDelta)
                .containsExactly(tuple("RESERVE", 5), tuple("RELEASE", -2));
    }

    @Test
    void F4_2b_cancelledOrderReleasesEverything() {
        UUID shirt = sku();
        TestOrder order = new TestOrder();
        apply(demand(order, 1, want(0, shirt, 5)));
        apply(demand(order, 2, want(0, shirt, 0)));

        assertThat(db.openReservations(order.id)).isEmpty();
        assertThat(db.reservations(order.id)).extracting(ReservationRow::status).containsExactly("Released");
        assertThat(db.stock(shirt).orElseThrow().reserved()).isZero();
        assertThat(db.mismatches(workspaceId)).isZero();
    }

    // Tin hủy tới trước tin tạo: không giữ gì, và tin tạo (version cũ hơn) tới sau cũng không giữ.
    @Test
    void F4_2b_cancelArrivingBeforeCreateReservesNothing() {
        UUID shirt = sku();
        TestOrder order = new TestOrder();
        apply(demand(order, 2, want(0, shirt, 0)));
        apply(demand(order, 1, want(0, shirt, 2)));

        assertThat(db.reservations(order.id)).isEmpty();
        assertThat(db.ledger(shirt)).isEmpty();
        assertThat(db.orderState(order.id).orElseThrow().orderVersion()).isEqualTo(2);
    }

    // Event mang trạng thái đích của cả Order, nên dòng vắng mặt là dòng không còn cần tồn.
    @Test
    void F4_2b_lineMissingFromDemandIsReleased() {
        UUID shirt = sku();
        UUID hat = sku();
        TestOrder order = new TestOrder();
        apply(demand(order, 1, want(0, shirt, 1), want(1, hat, 1)));
        apply(demand(order, 2, want(0, shirt, 1)));

        assertThat(db.stock(shirt).orElseThrow().reserved()).isEqualTo(1);
        assertThat(db.stock(hat).orElseThrow().reserved()).isZero();
    }

    @Test
    void BR16_unmappedLineReleasesItsReservation() {
        UUID shirt = sku();
        TestOrder order = new TestOrder();
        apply(demand(order, 1, want(0, shirt, 2)));
        apply(demand(order, 2, want(0, null, 2)));

        assertThat(db.openReservations(order.id)).isEmpty();
        assertThat(db.stock(shirt).orElseThrow().reserved()).isZero();
        assertThat(db.mismatches(workspaceId)).isZero();
    }

    @Test
    void BR16_remappedLineMovesItsReservationToTheNewSku() {
        UUID wrong = sku();
        UUID right = sku();
        TestOrder order = new TestOrder();
        apply(demand(order, 1, want(0, wrong, 2)));
        apply(demand(order, 2, want(0, right, 2)));

        assertThat(db.stock(wrong).orElseThrow().reserved()).isZero();
        assertThat(db.stock(right).orElseThrow().reserved()).isEqualTo(2);
        assertThat(db.openReservations(order.id)).extracting(ReservationRow::masterSkuId).containsExactly(right);
        assertThat(db.mismatches(workspaceId)).isZero();
    }

    // BR-15: hai Listing khác nhau của một Order có thể cùng ghép với một Master SKU.
    @Test
    void BR18_twoLinesOfOneOrderOnTheSameSkuBothReserve() {
        UUID shirt = sku();
        setOnHand(shirt, 0, 1);
        TestOrder order = new TestOrder();
        apply(demand(order, 1, want(0, shirt, 1), want(1, shirt, 1)));

        assertThat(db.openReservations(order.id)).hasSize(2);
        assertThat(db.stock(shirt).orElseThrow().available()).isEqualTo(-1);
        assertThat(db.isShort(order.id)).isTrue();
        assertThat(db.mismatches(workspaceId)).isZero();
    }

    @Test
    void BR19_reservesBelowZeroAndFlagsTheOrderThatDidNotFit() {
        UUID shirt = sku();
        setOnHand(shirt, 0, 1);
        TestOrder first = placeOrder(shirt, 1);
        TestOrder second = placeOrder(shirt, 1);
        TestOrder third = placeOrder(shirt, 1);

        assertThat(db.stock(shirt).orElseThrow().available()).isEqualTo(-2);
        assertThat(db.isShort(first.id)).isFalse();
        assertThat(db.isShort(second.id)).isTrue();
        assertThat(db.isShort(third.id)).isTrue();
        assertThat(db.oversells(shirt)).isEqualTo(2);
    }

    @Test
    void BR19_undeclaredSkuNeverFlagsNorCountsAsOversell() {
        UUID shirt = sku();
        TestOrder order = placeOrder(shirt, 3);

        assertThat(db.stock(shirt).orElseThrow().declared()).isFalse();
        assertThat(db.stock(shirt).orElseThrow().available()).isEqualTo(-3);
        assertThat(db.isShort(order.id)).isFalse();
        assertThat(db.oversells(shirt)).isZero();
    }

    @Test
    void BR19_cancellingAnotherOrderClearsTheShortOrder() {
        UUID shirt = sku();
        setOnHand(shirt, 0, 1);
        TestOrder first = placeOrder(shirt, 1);
        TestOrder second = placeOrder(shirt, 1);
        assertThat(db.isShort(second.id)).isTrue();

        apply(demand(first, 2, want(0, shirt, 0)));

        assertThat(db.stock(shirt).orElseThrow().available()).isZero();
        assertThat(db.isShort(second.id)).isFalse();
    }

    @Test
    void BR19_cancelledShortOrderLosesItsFlag() {
        UUID shirt = sku();
        setOnHand(shirt, 0, 0);
        TestOrder order = placeOrder(shirt, 1);
        assertThat(db.isShort(order.id)).isTrue();

        apply(demand(order, 2, want(0, shirt, 0)));

        assertThat(db.isShort(order.id)).isFalse();
    }
}
