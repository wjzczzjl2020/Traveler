package com.traveler.compat.jade;

import com.traveler.entity.TravelerEntity;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;

/** 仅在安装 Jade 时由其扫描加载；未安装时不会加载任何 compat/jade 类。 */
@WailaPlugin
public final class TravelerJadePlugin implements IWailaPlugin {
    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerEntityDataProvider(TravelerJadeProvider.INSTANCE, TravelerEntity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerEntityComponent(TravelerJadeProvider.INSTANCE, TravelerEntity.class);
        registration.registerEntityIcon(TravelerJadeProvider.INSTANCE, TravelerEntity.class);
    }
}
