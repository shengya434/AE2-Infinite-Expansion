package com.ae2addon.init;

import com.ae2addon.block.multiblock.city.CityPart;
import com.ae2addon.block.multiblock.qianji.QianJiControllerBE;
import com.ae2addon.block.multiblock.qianji.QianJiAccessPointBE;
import com.ae2addon.block.multiblock.qianji.AssemblerControllerBE;
import com.ae2addon.block.multiblock.qianji.CpuControllerBE;
import com.ae2addon.block.multiblock.qianji.DriveControllerBE;

import com.ae2addon.AE2Addon;
import com.ae2addon.block.InfiniteCraftingStorageBE;
import com.ae2addon.block.InfiniteCoProcessingBE;
import com.ae2addon.block.InfiniteInterfaceBE;
import com.ae2addon.block.IntegratedCPUBE;
import com.ae2addon.block.AssemblerCoreBE;
import com.ae2addon.block.InfiniteDriveBE;
import com.ae2addon.block.QianJiBE;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

/**
 * AE2 Addon 方块实体注册
 */
public class ModBlockEntities {

    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(ForgeRegistries.BLOCK_ENTITY_TYPES, AE2Addon.MODID);

    // ── 已有 ──

    public static final RegistryObject<BlockEntityType<InfiniteCraftingStorageBE>> INFINITE_CRAFTING_STORAGE =
            BLOCK_ENTITIES.register("infinite_crafting_storage",
                    () -> BlockEntityType.Builder.of(
                            InfiniteCraftingStorageBE::new,
                            ModBlocks.INFINITE_CRAFTING_STORAGE.get()
                    ).build(null));

    public static final RegistryObject<BlockEntityType<InfiniteCoProcessingBE>> INFINITE_CO_PROCESSING =
            BLOCK_ENTITIES.register("infinite_co_processing",
                    () -> BlockEntityType.Builder.of(
                            InfiniteCoProcessingBE::new,
                            ModBlocks.INFINITE_CO_PROCESSING.get()
                    ).build(null));

    // ── 新增 ──

    public static final RegistryObject<BlockEntityType<IntegratedCPUBE>> INTEGRATED_CPU =
            BLOCK_ENTITIES.register("integrated_cpu",
                    () -> BlockEntityType.Builder.of(
                            IntegratedCPUBE::new,
                            ModBlocks.INTEGRATED_CPU.get()
                    ).build(null));

    // ── ME接口（无限级） ──

    public static final RegistryObject<BlockEntityType<InfiniteInterfaceBE>> INFINITE_INTERFACE =
            BLOCK_ENTITIES.register("infinite_interface",
                    () -> BlockEntityType.Builder.of(
                            InfiniteInterfaceBE::new,
                            ModBlocks.INFINITE_INTERFACE.get()
                    ).build(null));

    // ── 无限级装配处理器（v0.3 M3）──

    public static final RegistryObject<BlockEntityType<AssemblerCoreBE>> ASSEMBLER_CORE =
            BLOCK_ENTITIES.register("assembler_core",
                    () -> BlockEntityType.Builder.of(
                            AssemblerCoreBE::new,
                            ModBlocks.ASSEMBLER_CORE.get()
                    ).build(null));

    // ── 2.0 WIP（2026-08-11 备份恢复，2026-09-14 拾起）──

    public static final RegistryObject<BlockEntityType<InfiniteDriveBE>> INFINITE_DRIVE =
            BLOCK_ENTITIES.register("infinite_drive",
                    () -> BlockEntityType.Builder.of(
                            InfiniteDriveBE::new,
                            ModBlocks.INFINITE_DRIVE.get()
                    ).build(null));

    public static final RegistryObject<BlockEntityType<QianJiBE>> QIAN_JI =
            BLOCK_ENTITIES.register("qianji",
                    () -> BlockEntityType.Builder.of(
                            QianJiBE::new,
                            ModBlocks.QIAN_JI.get()
                    ).build(null));

    public static final RegistryObject<BlockEntityType<QianJiControllerBE>> QIANJI_CONTROLLER =
            BLOCK_ENTITIES.register(CityPart.CONTROLLER.id(), () -> BlockEntityType.Builder.of(
                    QianJiControllerBE::new, ModBlocks.CITY.get(CityPart.CONTROLLER).get()).build(null));

    public static final RegistryObject<BlockEntityType<QianJiAccessPointBE>> QIANJI_ACCESS_POINT =
            BLOCK_ENTITIES.register(CityPart.ACCESS_POINT.id(), () -> BlockEntityType.Builder.of(
                    QianJiAccessPointBE::new, ModBlocks.CITY.get(CityPart.ACCESS_POINT).get()).build(null));

    public static final RegistryObject<BlockEntityType<DriveControllerBE>> QIANJI_DRIVE_CONTROLLER =
            BLOCK_ENTITIES.register(CityPart.DRIVE_CONTROLLER.id(), () -> BlockEntityType.Builder.of(
                    DriveControllerBE::new, ModBlocks.CITY.get(CityPart.DRIVE_CONTROLLER).get()).build(null));

    public static final RegistryObject<BlockEntityType<AssemblerControllerBE>> QIANJI_ASSEMBLER_CONTROLLER =
            BLOCK_ENTITIES.register(CityPart.ASSEMBLER_CONTROLLER.id(), () -> BlockEntityType.Builder.of(
                    AssemblerControllerBE::new, ModBlocks.CITY.get(CityPart.ASSEMBLER_CONTROLLER).get()).build(null));

    public static final RegistryObject<BlockEntityType<CpuControllerBE>> QIANJI_CPU_CONTROLLER =
            BLOCK_ENTITIES.register(CityPart.CPU_CONTROLLER.id(), () -> BlockEntityType.Builder.of(
                    CpuControllerBE::new, ModBlocks.CITY.get(CityPart.CPU_CONTROLLER).get()).build(null));
}
