package io.github.hoangduoc0603.commercehub.inventory.application.port.in;

// On hand đã đổi kể từ lúc người dùng mở form (F4.1b). REST trả 409 kèm currentOnHand.
public class StaleOnHandException extends RuntimeException {

    private final int currentOnHand;

    public StaleOnHandException(int currentOnHand) {
        super("On hand has changed, current value is " + currentOnHand);
        this.currentOnHand = currentOnHand;
    }

    public int currentOnHand() {
        return currentOnHand;
    }
}
