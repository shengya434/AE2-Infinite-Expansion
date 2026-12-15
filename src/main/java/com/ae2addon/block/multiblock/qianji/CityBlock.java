package com.ae2addon.block.multiblock.qianji;

import com.ae2addon.block.multiblock.city.CityPart;
import com.ae2addon.block.multiblock.module.DetachReason;
import com.ae2addon.init.ModBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.network.NetworkHooks;

import java.util.ArrayList;

public class CityBlock extends BaseEntityBlock {
    static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private final CityPart part;

    public static Block create(CityPart part) {
        Properties properties = Properties.of().strength(3.0F, 6.0F);
        return switch (part) {
            case CONTROLLER -> new Controller(properties);
            case ACCESS_POINT, DRIVE_CONTROLLER, ASSEMBLER_CONTROLLER, CPU_CONTROLLER -> new CityBlock(part, properties);
            default -> new Block(properties);
        };
    }

    private static final class Controller extends CityBlock {
        Controller(Properties properties) {
            super(CityPart.CONTROLLER, properties);
            registerDefaultState(defaultBlockState().setValue(FACING, Direction.SOUTH));
        }

        @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
            builder.add(FACING);
        }

        @Override public BlockState getStateForPlacement(BlockPlaceContext context) {
            return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
        }

        @Override public BlockState rotate(BlockState state, Rotation rotation) {
            return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
        }
    }

    private CityBlock(CityPart part, Properties properties) {
        super(properties);
        this.part = part;
    }

    @Override public RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return switch (part) {
            case CONTROLLER -> new QianJiControllerBE(pos, state);
            case ACCESS_POINT -> new QianJiAccessPointBE(pos, state);
            case DRIVE_CONTROLLER -> new DriveControllerBE(pos, state);
            case ASSEMBLER_CONTROLLER -> new AssemblerControllerBE(pos, state);
            case CPU_CONTROLLER -> new CpuControllerBE(pos, state);
            default -> throw new IllegalStateException(part.name());
        };
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return switch (part) {
            case CONTROLLER -> createTickerHelper(type, ModBlockEntities.QIANJI_CONTROLLER.get(),
                    (world, pos, block, frame) -> frame.tick());
            case ACCESS_POINT -> createTickerHelper(type, ModBlockEntities.QIANJI_ACCESS_POINT.get(),
                    (world, pos, block, point) -> point.tick());
            case ASSEMBLER_CONTROLLER -> createTickerHelper(type, ModBlockEntities.QIANJI_ASSEMBLER_CONTROLLER.get(),
                    (world, pos, block, assembler) -> assembler.tick());
            case CPU_CONTROLLER -> createTickerHelper(type, ModBlockEntities.QIANJI_CPU_CONTROLLER.get(),
                    (world, pos, block, cpu) -> cpu.tick());
            default -> null;
        };
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        if (part == CityPart.ACCESS_POINT) return InteractionResult.PASS;
        if (player instanceof ServerPlayer server && player.distanceToSqr(pos.getCenter()) <= 64) {
            if (level.getBlockEntity(pos) instanceof QianJiControllerBE frame) {
                NetworkHooks.openScreen(server, frame, pos);
            } else if (level.getBlockEntity(pos) instanceof DriveControllerBE drive) {
                drive.openMenu(player);
            } else if (level.getBlockEntity(pos) instanceof CityModule module) {
                if (!module.canUse(player)) {
                    player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                            "gui.ae2addon.city.detached"), true);
                } else if (module instanceof AssemblerControllerBE) {
                    com.ae2addon.gui.AssemblerMenu.open(player, pos);
                } else if (module instanceof CpuControllerBE cpu) {
                    cpu.syncGrid();
                    if (cpu.getActionableNode() == null) {
                        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(
                                "gui.ae2addon.city.offline"), true);
                    } else {
                        appeng.menu.MenuOpener.open(com.ae2addon.init.ModMenuTypes.INTEGRATED_CPU.get(),
                                player, appeng.menu.locator.MenuLocators.forBlockEntity(cpu));
                    }
                }
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!level.isClientSide && !next.is(this)) {
            var be = level.getBlockEntity(pos);
            if (be instanceof QianJiControllerBE frame) frame.broken();
            if (be instanceof CpuControllerBE cpu) cpu.releaseContents();
            if (be instanceof CityModule module) module.detach(DetachReason.MODULE_BROKEN);
            if (be instanceof AssemblerControllerBE assembler) assembler.dropPatterns();
            if (be instanceof DriveControllerBE drive) {
                if (drive.cluster() != null) drive.cluster().remove(drive, DetachReason.MODULE_BROKEN);
                var contents = new ArrayList<ItemStack>();
                drive.addAdditionalDrops(level, pos, contents);
                for (var stack : contents) popResource(level, pos, stack);
            }
        }
        super.onRemove(state, level, pos, next, moving);
    }
}
