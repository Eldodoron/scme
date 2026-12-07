package com.eldodoron.Scme.client.compat;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeFogRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiFogRenderParam;

import java.awt.Color;

/**
 * Isolated DH API 7.0+ hook for observing Distant Horizons' fog parameters without loading
 * API 7.0+ types on older Distant Horizons versions.
 */
final class DistantHorizonsApi7Hooks {

    private DistantHorizonsApi7Hooks() {
    }

    static void registerFogObserver() {
        DhApi.events.bind(DhApiBeforeFogRenderEvent.class, createFogObserver());
    }

    static DhApiBeforeFogRenderEvent createFogObserver() {
        return new DhApiBeforeFogRenderEvent() {
            @Override
            public void beforeRender(DhApiCancelableEventParam<DhApiBeforeFogRenderEvent.EventParam> event) {
                DhApiBeforeFogRenderEvent.EventParam param = event != null ? event.value : null;
                DhApiFogRenderParam orig = param != null ? param.getOriginalFogRenderParam() : null;
                Color fogColor = orig != null ? orig.getFogColor() : null;
                if (fogColor != null) {
                    DistantHorizonsCompat.recordCapturedDhFogColor(fogColor.getRGB() & 0xFFFFFF);
                }
            }
        };
    }
}
