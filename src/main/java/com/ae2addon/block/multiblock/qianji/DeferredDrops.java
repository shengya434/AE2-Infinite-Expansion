package com.ae2addon.block.multiblock.qianji;

import com.ae2addon.block.multiblock.city.CityPart;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.List;

/** 主控已拆且第三方拦截掉落实体时，维度存档暂存未交付的单件材料。 */
final class DeferredDrops extends SavedData {
    private static final String KEY = "ae2addon_qianji_refunds";
    private record Drop(BlockPos pos, CityPart part) {}
    private final List<Drop> drops = new ArrayList<>();

    static boolean drop(ServerLevel level, BlockPos pos, CityPart part) {
        var p = pos.getCenter();
        var item = new ItemEntity(level, p.x, p.y + 0.6, p.z, new ItemStack(CityData.block(part)));
        item.setDefaultPickUpDelay();
        return level.addFreshEntity(item);
    }

    static void defer(ServerLevel level, BlockPos pos, CityPart part) {
        var data = level.getDataStorage().computeIfAbsent(DeferredDrops::load, DeferredDrops::new, KEY);
        data.drops.add(new Drop(pos, part));
        data.setDirty();
    }

    static void retry(ServerLevel level) {
        var data = level.getDataStorage().get(DeferredDrops::load, KEY);
        if (data == null || data.drops.isEmpty()) return;
        for (var entry : List.copyOf(data.drops)) {
            if (CityData.loaded(level, entry.pos) && drop(level, entry.pos, entry.part)) {
                data.drops.remove(entry);
                data.setDirty();
            }
        }
    }

    private static DeferredDrops load(CompoundTag tag) {
        var data = new DeferredDrops();
        for (var element : tag.getList("drops", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) element;
            data.drops.add(new Drop(BlockPos.of(row.getLong("pos")), CityPart.of(row.getString("part"))));
        }
        return data;
    }

    @Override public CompoundTag save(CompoundTag tag) {
        var list = new ListTag();
        for (var entry : drops) {
            var row = new CompoundTag();
            row.putLong("pos", entry.pos.asLong());
            row.putString("part", entry.part.design());
            list.add(row);
        }
        tag.put("drops", list);
        return tag;
    }
}
