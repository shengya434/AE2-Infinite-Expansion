package com.ae2addon.block.multiblock.city;

import java.util.Objects;

/** 调用方提供的只读查询。每个目标世界坐标只读一次，返回值不得为 null。 */
@FunctionalInterface
public interface BlockQuery {
    Reading at(Pos world);

    /** 已知实体、已知空气或暂时未知。 */
    sealed interface Reading permits Block, Special {}

    /** 实体的原始设计名称。保留标记 AIR 只能通过 Special.AIR 返回。 */
    record Block(String name) implements Reading {
        public Block {
            Objects.requireNonNull(name);
            if (CityTemplate.AIR.equals(name)) {
                throw new IllegalArgumentException("空气请使用 Special.AIR");
            }
        }
    }

    /** AIR 参与比对，UNKNOWN 仅计数。 */
    enum Special implements Reading { AIR, UNKNOWN }
}
