package appeng.api.crafting;

import appeng.api.stacks.GenericStack;

public interface IPatternDetails {
    IInput[] getInputs();
    GenericStack[] getOutputs();

    record IInput(long getMultiplier, GenericStack... getPossibleInputs) {}
}
