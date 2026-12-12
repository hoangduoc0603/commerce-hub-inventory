package io.github.hoangduoc0603.commercehub.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;

import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.InventoryDb.LedgerRow;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StaleOnHandException;
import org.junit.jupiter.api.Test;

// Case 3: khai báo và điều chỉnh tồn (F4.1b, BR-21), cùng tác động lên Short order (BR-19). Seam: cổng
// StockDeclarations.
class StockDeclarationTests extends InventoryTestSupport {

    @Test
    void BR21_firstSetOnHandDeclaresTheSku() {
        UUID shirt = sku();
        setOnHand(shirt, 0, 10);

        var stock = db.stock(shirt).orElseThrow();
        assertThat(stock.declared()).isTrue();
        assertThat(stock.onHand()).isEqualTo(10);
        assertThat(db.ledger(shirt)).extracting(LedgerRow::type, LedgerRow::onHandDelta, LedgerRow::actorId)
                .containsExactly(tuple("DECLARE", 10, ACTOR));
    }

    @Test
    void BR21_declaringZeroCountsAsDeclared() {
        UUID shirt = sku();
        setOnHand(shirt, 0, 0);

        assertThat(db.stock(shirt).orElseThrow().declared()).isTrue();
    }

    @Test
    void BR21_firstAdjustmentDeclaresTheSku() {
        UUID shirt = sku();
        adjust(shirt, 7);

        var stock = db.stock(shirt).orElseThrow();
        assertThat(stock.declared()).isTrue();
        assertThat(stock.onHand()).isEqualTo(7);
        assertThat(db.ledger(shirt)).extracting(LedgerRow::type, LedgerRow::onHandDelta)
                .containsExactly(tuple("ADJUST", 7));
    }

    @Test
    void F4_1b_setOnHandWithStaleExpectedValueIsRejectedAndChangesNothing() {
        UUID shirt = sku();
        setOnHand(shirt, 0, 10);
        adjust(shirt, -1);

        var rejection = catchThrowableOfType(StaleOnHandException.class, () -> setOnHand(shirt, 10, 15));

        assertThat(rejection).isNotNull();
        assertThat(rejection.currentOnHand()).isEqualTo(9);
        assertThat(db.stock(shirt).orElseThrow().onHand()).isEqualTo(9);
        assertThat(db.ledger(shirt)).hasSize(2);
    }

    @Test
    void BR19_firstDeclarationBelowReservedFlagsEveryOpenOrderWithoutOversell() {
        UUID shirt = sku();
        TestOrder first = placeOrder(shirt, 1);
        TestOrder second = placeOrder(shirt, 1);

        setOnHand(shirt, 0, 1);

        assertThat(db.stock(shirt).orElseThrow().available()).isEqualTo(-1);
        assertThat(db.isShort(first.id)).isTrue();
        assertThat(db.isShort(second.id)).isTrue();
        assertThat(db.oversells(shirt)).isZero();
    }

    @Test
    void BR19_shortOrderClearsWhenStockIsAddedBack() {
        UUID shirt = sku();
        setOnHand(shirt, 0, 0);
        TestOrder order = placeOrder(shirt, 2);
        assertThat(db.isShort(order.id)).isTrue();

        adjust(shirt, 1);
        assertThat(db.isShort(order.id)).as("Available is still -1").isTrue();

        adjust(shirt, 1);
        assertThat(db.isShort(order.id)).as("Available is 0").isFalse();
    }

    @Test
    void BR19_shortOrderStaysWhileAnotherOfItsSkusIsStillNegative() {
        UUID shirt = sku();
        UUID hat = sku();
        setOnHand(shirt, 0, 0);
        setOnHand(hat, 0, 0);
        TestOrder order = new TestOrder();
        apply(demand(order, 1, want(0, shirt, 1), want(1, hat, 1)));

        adjust(shirt, 1);
        assertThat(db.isShort(order.id)).as("hat is still -1").isTrue();

        adjust(hat, 1);
        assertThat(db.isShort(order.id)).isFalse();
    }
}
