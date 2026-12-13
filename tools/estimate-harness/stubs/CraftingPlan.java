package appeng.crafting;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import java.util.Map;

public record CraftingPlan(GenericStack output, long bytes, boolean simulation, boolean multiplePaths,
                           KeyCounter used, KeyCounter emitted, KeyCounter missing,
                           Map<IPatternDetails, Long> patternTimes) implements ICraftingPlan {}
