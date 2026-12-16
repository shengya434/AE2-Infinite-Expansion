package com.ae2addon.block;

import com.ae2addon.block.multiblock.StructureMatcher;
import com.ae2addon.block.multiblock.preset.ClassicFamily;
import com.ae2addon.util.ChatLog;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;
import org.jetbrains.annotations.NotNull;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraftforge.network.NetworkHooks;
import org.jetbrains.annotations.Nullable;

/**
 * 千机·阿比舒（无限级）核心方块。
 * <p>
 * 3×3×3 多方块，无视一切配方条件，只考虑输入输出。
 * 结构材料：下界合金块、龙蛋。
 * 额定耗电基于催化剂等级：×1 / ×4 / ×20 / ×400（基值 20000 AE/t）
 */
public class QianJiBlock extends BaseEntityBlock {

    public QianJiBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.COLOR_BLACK)
                .strength(50.0f, 1200.0f)
                .requiresCorrectToolForDrops()
                .lightLevel(s -> 8));
    }

    @Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos,
                                 Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;

        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof QianJiBE qianji)) return InteractionResult.FAIL;

        // 木棍右键 && 未成型 → 尝试成型
        if (player.getItemInHand(hand).getItem() == Items.STICK && !qianji.isFormed()) {
            if (tryForm((ServerLevel) level, pos, qianji, player)) {
                ChatLog.ok(level, pos, "千机成型成功！（朝向："
                        + StructureMatcher.describe(qianji.getFacing()) + "）");
                return InteractionResult.SUCCESS;
            }
            ChatLog.err(level, pos, "千机结构不匹配，无法成型");
            return InteractionResult.FAIL;
        }

        // 已成型 → 打开 GUI
        if (qianji.isFormed()) {
            if (!player.isCrouching()) {
                NetworkHooks.openScreen((net.minecraft.server.level.ServerPlayer) player, qianji, pos);
            }
            return InteractionResult.SUCCESS;
        }

        return InteractionResult.FAIL;
    }

    /**
     * 检测并成型 3×3×3 多方块（**四个水平朝向都认** —— 2026-09-15：完善方向检测）
     */
    private boolean tryForm(ServerLevel level, BlockPos corePos, QianJiBE be, Player player) {
        var match = checkStructure(level, corePos, player);
        if (match == null) return false;

        // 生存模式消耗结构材料，防止刷材料
        if (!player.isCreative()) {
            for (BlockPos p : match.toConsume()) level.destroyBlock(p, false);
        }
        be.setFacing(match.front());
        be.setFormed(true);
        return true;
    }

    @Nullable
    private StructureMatcher.Match checkStructure(ServerLevel level, BlockPos pos, Player player) {
        var result = StructureMatcher.match(level, ClassicFamily.QIANJI, pos);
        var template = result.template();
        spawnCornerParticles(level, result.origin(pos), template.width(), template.height(), template.depth());
        if (result.match() != null) return result.match();

        for (var problem : result.problems()) {
            spawnParticles(level, problem.pos());
            String expectedName = problem.expectedName();
            if ("空气".equals(expectedName)) {
                player.sendSystemMessage(Component.literal("§b✗ " + formatPos(problem.pos())
                        + " 应为空气，但找到了 " + blockName(problem.found())));
            } else {
                ChatLog.err(level, problem.pos(), "应为 " + expectedName
                        + "，但找到了 " + blockName(problem.found()));
            }
        }
        return null;
    }

    // ── 调试辅助方法 ──

    private static String formatPos(BlockPos p) {
        return "§e" + p.getX() + " " + p.getY() + " " + p.getZ() + "§r";
    }

    private static String blockName(BlockState state) {
        return "§7" + state.getBlock().getName().getString() + "§r";
    }

    private static void spawnParticles(ServerLevel level, BlockPos pos) {
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
                pos.getX() + 0.5, pos.getY() + 1.0, pos.getZ() + 0.5,
                5, 0.3, 0.3, 0.3, 0.02);
    }

    private static void spawnCornerParticles(ServerLevel level, BlockPos origin, int w, int h, int d) {
        int[] xs = {0, w - 1};
        int[] ys = {0, h - 1};
        int[] zs = {0, d - 1};
        for (int ix : xs) {
            for (int iy : ys) {
                for (int iz : zs) {
                    BlockPos corner = origin.offset(ix, iy, iz);
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.DRAGON_BREATH,
                            corner.getX() + 0.5, corner.getY() + 0.5, corner.getZ() + 0.5,
                            2, 0, 0, 0, 0);
                }
            }
        }
    }

    @Override
    public net.minecraft.world.level.block.RenderShape getRenderShape(BlockState state) {
        return net.minecraft.world.level.block.RenderShape.MODEL;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new QianJiBE(pos, state);
    }
}
