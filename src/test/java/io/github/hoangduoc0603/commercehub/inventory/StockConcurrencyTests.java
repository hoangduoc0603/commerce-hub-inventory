package io.github.hoangduoc0603.commercehub.inventory;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;

import io.github.hoangduoc0603.commercehub.inventory.InventoryDb.ReservationRow;
import io.github.hoangduoc0603.commercehub.inventory.application.port.in.StaleOnHandException;
import org.junit.jupiter.api.Test;

// Case 3: nhiều luồng cùng ghi. Trên thật, hai Order cùng SKU nằm ở hai partition (key là orderId), nên hai consumer áp
// chúng cùng lúc; người dùng khai báo tồn xen vào giữa; rebalance làm một event được áp hai nơi cùng lúc.
class StockConcurrencyTests extends InventoryTestSupport {

    private static final int ROUNDS = 40;

    @Test
    void BR19_lastUnitSoldTwice() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID shirt = sku();
            setOnHand(shirt, 0, 1);
            TestOrder shopee = new TestOrder();
            TestOrder tiktok = new TestOrder();

            raceWithoutFailure(
                    () -> apply(demand(shopee, 1, want(0, shirt, 1))),
                    () -> apply(demand(tiktok, 1, want(0, shirt, 1))));

            assertThat(db.stock(shirt).orElseThrow().available()).as("round %d", round).isEqualTo(-1);
            assertThat(List.of(db.isShort(shopee.id), db.isShort(tiktok.id))).as("round %d", round)
                    .containsExactlyInAnyOrder(true, false);
            assertThat(db.oversells(shirt)).as("round %d", round).isEqualTo(1);
        }
        assertThat(db.mismatches(workspaceId)).isZero();
    }

    // SKU chưa từng có StockItem: cả hai Order cùng là lần gặp đầu.
    @Test
    void BR18_twoOrdersMeetingANewSkuAtOnceBothReserve() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID shirt = sku();
            raceWithoutFailure(
                    () -> apply(demand(new TestOrder(), 1, want(0, shirt, 2))),
                    () -> apply(demand(new TestOrder(), 1, want(0, shirt, 3))));

            assertThat(db.stock(shirt).orElseThrow().reserved()).as("round %d", round).isEqualTo(5);
        }
        assertThat(db.mismatches(workspaceId)).isZero();
    }

    @Test
    void F4_2a_ordersSharingSkusInDifferentOrderNeverFail() throws Exception {
        List<UUID> skus = List.of(sku(), sku(), sku(), sku());
        int threads = 8;
        int ordersPerThread = 25;
        List<Runnable> works = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            Random random = new Random(t);
            works.add(() -> {
                for (int i = 0; i < ordersPerThread; i++) {
                    List<UUID> shuffled = new ArrayList<>(skus);
                    Collections.shuffle(shuffled, random);
                    apply(demand(new TestOrder(), 1, want(0, shuffled.get(0), 1), want(1, shuffled.get(1), 1),
                            want(2, shuffled.get(2), 1), want(3, shuffled.get(3), 1)));
                }
            });
        }

        assertThat(race(works)).allMatch(Objects::isNull, "no failure");

        assertThat(skus).allSatisfy(sku ->
                assertThat(db.stock(sku).orElseThrow().reserved()).isEqualTo(threads * ordersPerThread));
        assertThat(db.mismatches(workspaceId)).isZero();
    }

    // Rebalance: consumer cũ chưa biết mình mất partition, consumer mới đã nhận lại đúng event đó.
    @Test
    void BR20_sameDemandAppliedByTwoConsumersAtOnceReservesOnce() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID shirt = sku();
            TestOrder order = new TestOrder();
            var event = demand(order, 1, want(0, shirt, 2));

            raceWithoutFailure(() -> apply(event), () -> apply(event));

            assertThat(db.reservations(order.id)).as("round %d", round).hasSize(1);
            assertThat(db.stock(shirt).orElseThrow().reserved()).as("round %d", round).isEqualTo(2);
            assertThat(db.ledger(shirt)).as("round %d", round).hasSize(1);
        }
    }

    // Hai version của một Order, mỗi version ghép dòng sang một SKU khác, áp cùng lúc.
    @Test
    void BR20_twoVersionsOfOneOrderAppliedAtOnceKeepTheNewest() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID first = sku();
            UUID second = sku();
            UUID third = sku();
            TestOrder order = new TestOrder();
            apply(demand(order, 1, want(0, first, 1)));

            raceWithoutFailure(
                    () -> apply(demand(order, 2, want(0, second, 2))),
                    () -> apply(demand(order, 3, want(0, third, 3))));

            assertThat(db.openReservations(order.id)).as("round %d", round)
                    .extracting(ReservationRow::masterSkuId).containsExactly(third);
            assertThat(db.stock(first).orElseThrow().reserved()).as("round %d", round).isZero();
            assertThat(db.stock(second).map(InventoryDb.StockRow::reserved).orElse(0)).as("round %d", round).isZero();
            assertThat(db.stock(third).orElseThrow().reserved()).as("round %d", round).isEqualTo(3);
            assertThat(db.orderState(order.id).orElseThrow().orderVersion()).as("round %d", round).isEqualTo(3);
        }
        assertThat(db.mismatches(workspaceId)).isZero();
    }

    @Test
    void F4_1b_twoPeopleSettingOnHandFromTheSameFormOnlyOneWins() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID shirt = sku();
            setOnHand(shirt, 0, 10);

            List<Throwable> failures = race(List.<Runnable>of(
                    () -> setOnHand(shirt, 10, 15),
                    () -> setOnHand(shirt, 10, 20)));

            assertThat(failures).as("round %d", round).filteredOn(Objects::nonNull)
                    .singleElement().isInstanceOf(StaleOnHandException.class);
            assertThat(db.ledger(shirt)).as("round %d", round).hasSize(2);
        }
        assertThat(db.mismatches(workspaceId)).isZero();
    }

    // Một Order thiếu hai SKU; hai người nhập bù hai SKU cùng lúc. Sau đó không SKU nào còn âm, nên cờ phải gỡ.
    @Test
    void BR19_twoSkusRestockedAtOnceClearTheShortOrder() throws Exception {
        for (int round = 0; round < ROUNDS; round++) {
            UUID shirt = sku();
            UUID hat = sku();
            setOnHand(shirt, 0, 0);
            setOnHand(hat, 0, 0);
            TestOrder order = new TestOrder();
            apply(demand(order, 1, want(0, shirt, 1), want(1, hat, 1)));
            assertThat(db.isShort(order.id)).as("round %d", round).isTrue();

            raceWithoutFailure(() -> adjust(shirt, 1), () -> adjust(hat, 1));

            assertThat(db.isShort(order.id)).as("round %d", round).isFalse();
        }
    }

    // Tải trộn: đơn mới, đổi số lượng, ghép lại, hủy, điều chỉnh tồn, trên vài SKU nóng. Không thao tác nào được lỗi.
    // Cuối cùng nhập đủ hàng cho mọi SKU: không còn Short order nào.
    @Test
    void BR29_mixedLoadKeepsBalancesEqualToLedger() throws Exception {
        List<UUID> skus = List.of(sku(), sku(), sku());
        for (UUID sku : skus) {
            setOnHand(sku, 0, 5);
        }
        List<Runnable> works = new ArrayList<>();
        for (int t = 0; t < 8; t++) {
            Random random = new Random(1_000 + t);
            works.add(() -> {
                for (int i = 0; i < 15; i++) {
                    TestOrder order = new TestOrder();
                    for (int version = 1; version <= 3; version++) {
                        apply(demand(order, version,
                                want(0, skus.get(random.nextInt(3)), random.nextInt(4)),
                                want(1, skus.get(random.nextInt(3)), random.nextInt(3))));
                    }
                    adjust(skus.get(random.nextInt(3)), random.nextInt(5) - 1);
                }
            });
        }

        assertThat(race(works)).allMatch(Objects::isNull, "no failure");
        assertThat(db.mismatches(workspaceId)).isZero();

        for (UUID sku : skus) {
            adjust(sku, 10_000);
        }
        assertThat(db.shortOrders(workspaceId)).isZero();
    }
}
