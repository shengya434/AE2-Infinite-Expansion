package com.ae2addon.block.multiblock;

import com.ae2addon.block.multiblock.city.Facing;
import com.ae2addon.block.multiblock.city.Pos;
import com.ae2addon.block.multiblock.preset.ClassicFamily;
import com.ae2addon.block.multiblock.preset.PresetMatcher;
import com.ae2addon.block.multiblock.preset.PresetTemplate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.StringJoiner;

/** 经典结构的世界查询、匹配结果与旧提示格式适配。 */
public final class StructureMatcher {
    private StructureMatcher() {}

    public record Problem(BlockPos pos, String expectedName, BlockState found) {}
    public record Match(Direction body, Direction front, List<BlockPos> toConsume) {}
    public record Result(PresetTemplate template, @Nullable Match match, List<Problem> problems) {
        public BlockPos origin(BlockPos core) {
            return originFor(core, match == null ? Direction.SOUTH : match.body(), blockPos(template.coreOffset()));
        }
    }

    public static Result match(ServerLevel level, ClassicFamily family, BlockPos core) {
        var result = PresetMatcher.match(family, new Pos(core.getX(), core.getY(), core.getZ()),
                (x, y, z) -> blockId(level.getBlockState(new BlockPos(x, y, z))));
        var hit = result.match();
        if (hit != null) {
            var positions = hit.toConsume().stream().map(StructureMatcher::blockPos).toList();
            return new Result(hit.template(), new Match(direction(hit.body()), direction(hit.front()), positions), List.of());
        }

        // 旧巨图报最后一次尝试的四向坐标，另两机始终按南向定位粒子与提示。
        boolean cpu = family == ClassicFamily.INTEGRATED_CPU;
        var errors = cpu ? result.problems() : result.southProblems();
        var problems = errors.stream().map(error -> {
            BlockPos world = blockPos(error.world());
            String expected = cpu ? describeAllOrientations(result.template(), error) : displayName(error.expected().get(0));
            return new Problem(world, expected, level.getBlockState(world));
        }).toList();
        return new Result(result.template(), null, problems);
    }

    private static String blockId(BlockState state) {
        if (state.isAir()) return PresetTemplate.AIR;
        var key = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String id = key == null ? "" : key.toString();
        // 默认注册表可能对未注册方块返回空气键，不能据此放行留空格。
        return PresetTemplate.AIR.equals(id) ? "" : id;
    }

    static BlockPos blockPos(Pos pos) {
        return new BlockPos(pos.x(), pos.y(), pos.z());
    }

    private static Direction direction(Facing facing) {
        return Direction.valueOf(facing.name());
    }

    private static String displayName(String id) {
        if (PresetTemplate.AIR.equals(id)) return "空气";
        var block = IntegratedCpuStructure.byName(id);
        return block == null ? id : block.getName().getString();
    }

    private static String describeAllOrientations(PresetTemplate template, PresetMatcher.Problem error) {
        var descriptions = new StringJoiner(" | ");
        error.orientations().forEach((body, local) -> {
            Pos p = local.pos();
            String expected;
            if (!local.inBounds()) expected = "越界";
            else if (local.symbol() == '~') expected = "忽略格";
            else if (local.symbol() == '.') expected = "空气";
            else {
                var names = new StringJoiner(" / ");
                for (String id : template.declared().get(local.symbol())) {
                    String name = displayName(id);
                    for (String alt : PresetTemplate.replacementsOf(id)) name += "（或 " + displayName(alt) + "）";
                    names.add(name);
                }
                expected = names.toString();
            }
            descriptions.add("朝" + describe(direction(body)) + "→局部("
                    + p.x() + "," + p.y() + "," + p.z() + ")=" + expected);
        });
        return descriptions.toString();
    }

    /** 该朝向下结构最小角的世界坐标 */
    public static BlockPos originFor(BlockPos corePos, Direction body, BlockPos coreOffset) {
        Direction right = body.getCounterClockWise();
        return corePos.offset(
                -(right.getStepX() * coreOffset.getX() + body.getStepX() * coreOffset.getZ()),
                -coreOffset.getY(),
                -(right.getStepZ() * coreOffset.getX() + body.getStepZ() * coreOffset.getZ()));
    }

    /** 水平绕 Y 旋转若干次（只接受水平朝向；传入非水平时按 SOUTH 处理） */
    public static Direction rotateAroundY(Direction base, int quarterTurns) {
        Direction d = base != null && base.getAxis().isHorizontal() ? base : Direction.SOUTH;
        for (int i = 0; i < (quarterTurns & 3); i++) {
            d = d.getClockWise();
        }
        return d;
    }

    /** 朝向的中文名（聊天栏提示用） */
    public static String describe(Direction facing) {
        return switch (facing) {
            case NORTH -> "北";
            case SOUTH -> "南";
            case EAST -> "东";
            case WEST -> "西";
            default -> facing.getName();
        };
    }
}
