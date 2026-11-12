package com.janeluo.launcher.widget;

import android.content.Context;
import android.view.View;

import com.janeluo.launcher.persist.LauncherDb;

/** 小组件工厂：widgetType → WidgetCard 实例。 */
public final class WidgetFactory {
    public static View create(Context c, LauncherDb.Favorite f) {
        if (f == null || f.itemType != 0) return null;
        switch (f.widgetType) {
            case WidgetSpec.TYPE_MEDIA: return new MediaWidget(c, f);
            case WidgetSpec.TYPE_NAVI: return new NaviWidget(c, f);
            case WidgetSpec.TYPE_WEATHER: return new WeatherWidget(c, f);
            case WidgetSpec.TYPE_CLOCK: return new ClockWidget(c, f);
            case WidgetSpec.TYPE_VEHICLE: return new VehicleInfoWidget(c, f);
            case WidgetSpec.TYPE_TIRE: return new TireWidget(c, f);
            case WidgetSpec.TYPE_BT: return new BtWidget(c, f);
            case WidgetSpec.TYPE_RECENT: return new RecentAppsWidget(c, f);
            case WidgetSpec.TYPE_QUICK: return new QuickTilesWidget(c, f);
            case WidgetSpec.TYPE_OFFROAD: return new OffroadWidget(c, f);
            case WidgetSpec.TYPE_STATUS: return new StatusRailWidget(c, f);
            case WidgetSpec.TYPE_ENERGY: return new EnergyWidget(c, f);
            default: return null;
        }
    }

    private WidgetFactory() {}
}
