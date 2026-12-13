package appeng.api.stacks;

import java.util.HashMap;

public class KeyCounter extends HashMap<AEKey, Long> {
    public void add(AEKey key, long amount) {
        merge(key, amount, Long::sum);
    }
}
