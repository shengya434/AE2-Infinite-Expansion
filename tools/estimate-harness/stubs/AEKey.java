package appeng.api.stacks;

public record AEKey(String name) {
    private static final class EMC {}
    private static final EMC CURRENCY = new EMC();

    public Object getType() {
        return name.equals("emc") ? CURRENCY : this;
    }
}
