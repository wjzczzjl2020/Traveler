package com.traveler.entity;

import net.minecraft.world.entity.LivingEntity;

/**
 * 工作同伴作息时间表（按原版 dayTime：0 为清晨，12000 为 18:00，15000 为 21:00）。
 */
public final class TravelerSchedule {
    /** 18:00，工作同伴停止工作并进入傍晚休息阶段。 */
    public static final long EVENING_START = 12000L;
    /** 21:00，有绑定床的同伴回床休息。 */
    public static final long BEDTIME_START = 15000L;

    private TravelerSchedule() {
    }

    public static long timeOfDay(LivingEntity entity) {
        return Math.floorMod(entity.level().getDayTime(), 24000L);
    }

    public static boolean evening(LivingEntity entity) {
        return timeOfDay(entity) >= EVENING_START;
    }

    public static boolean bedtime(LivingEntity entity) {
        return timeOfDay(entity) >= BEDTIME_START;
    }
}
