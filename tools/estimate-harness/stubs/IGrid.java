package appeng.api.networking;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import java.util.Collection;

public interface IGrid {
    Service getCraftingService();

    interface Service {
        Collection<IPatternDetails> getCraftingFor(AEKey key);
    }
}
