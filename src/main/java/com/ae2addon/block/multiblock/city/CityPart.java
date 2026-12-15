package com.ae2addon.block.multiblock.city;

import java.util.Arrays;
import java.util.Map;
import java.util.stream.Collectors;

/** 运行时注册和模板校验共用的设计名表。 */
public enum CityPart {
    CONTROLLER("千机主控", "qianji_controller"),
    ACCESS_POINT("千机接入点", "qianji_access_point"),
    LINKER("千机链接器", "qianji_linker"),
    FRAME("框架构件", "qianji_frame"),
    PLATE("结构基板", "qianji_plate"),
    CONDUCTOR_PLATE("导能基板", "qianji_conductor_plate"),
    SHELL("结构外壳", "qianji_shell"),
    SPACETIME_MATRIX("时空稳定矩阵", "qianji_spacetime_matrix"),
    GRAVITY_CONSTRAINT("引力约束单元", "qianji_gravity_constraint"),
    SINGULARITY_CORE("奇点核心", "qianji_singularity_core"),
    VOID_CONCENTRATOR("虚空聚束器", "qianji_void_concentrator"),
    STORAGE_ARRAY("存储阵列单元", "qianji_storage_array"),
    VOID_STORAGE_CORE("虚空存储核心", "qianji_void_storage_core"),
    DRIVE_CONTROLLER("驱动器控制器", "qianji_drive_controller"),
    PRECISION_ASSEMBLER("精密装配单元", "qianji_precision_assembler"),
    MATTER_RECONSTRUCTOR("物质重构核心", "qianji_matter_reconstructor"),
    ASSEMBLER_CONTROLLER("装配控制器", "qianji_assembler_controller"),
    PARALLEL_UNIT("并行单元", "qianji_parallel_unit"),
    SUPERCOMPUTE_CORE("超算处理核心", "qianji_supercompute_core"),
    CPU_CONTROLLER("CPU 控制器", "qianji_cpu_controller");

    private static final Map<String, CityPart> BY_NAME = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(CityPart::design, part -> part));
    private final String design;
    private final String id;

    CityPart(String design, String id) {
        this.design = design;
        this.id = id;
    }

    public String design() { return design; }
    public String id() { return id; }

    public static CityPart of(String symbol) {
        CityPart part = BY_NAME.get(CityTemplate.canonical(symbol));
        if (part == null) throw new IllegalArgumentException(symbol);
        return part;
    }
}
