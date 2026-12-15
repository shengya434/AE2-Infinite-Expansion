package com.ae2addon.block.multiblock.city;

/** 单种材料的累计账。一次只允许有一件在途，预记与取料在同一服务端调用内结算。 */
public record BuildLedger(int withdrawn, int placed, int returned) {
    public static final BuildLedger ZERO = new BuildLedger(0, 0, 0);

    public BuildLedger {
        long pending = (long) withdrawn - placed - returned;
        if (placed < 0 || returned < 0 || pending < 0 || pending > 1) throw new IllegalArgumentException();
    }

    public int pendingRefund() { return withdrawn - placed - returned; }
    public BuildLedger reserve() { return new BuildLedger(withdrawn + 1, placed, returned); }
    public BuildLedger rollback() {
        if (pendingRefund() == 0) throw new IllegalStateException();
        return new BuildLedger(withdrawn - 1, placed, returned);
    }
    public BuildLedger commit() { return new BuildLedger(withdrawn, placed + 1, returned); }
    public BuildLedger refund() { return new BuildLedger(withdrawn, placed, returned + 1); }
}
