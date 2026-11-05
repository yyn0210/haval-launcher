package com.janeluo.launcher.data;

import android.content.Context;

import com.janeluo.launcher.data.adapter.GwmAdapterClient;
import com.janeluo.launcher.util.L;

/**
 * 车况桥：订阅 car.* 键（VEH-03~11），维护 VehicleState 并推送事件。
 * 键不可订阅或 adapter 未连接 → 该项数据为空（由组件渲染空态），不伪造数据。
 */
public class VehicleBridge {
    protected final Context ctx;
    protected volatile boolean demo;
    private final GwmAdapterClient client = GwmAdapterClient.getInstance();

    /** 订阅键表（附录 B 键速查） */
    public static final String[] KEYS = {
            "car.basic.vehicle_speed",
            "car.basic.remain_odometer",
            "car.ev_info.electric_mode_remain_odometer",
            "car.ev_info.fuel_mode_remain_odometer",
            "car.ev_info.cur_battery_power_percentage",
            "car.basic.total_odometer",
            "car.basic.cur_journey_odometer",
            "car.basic.avg_fuel_hundred_km_consumption",
            "car.ev_info.avg_ev_hundred_km_consumption",
            "car.basic.remain_fuel_percentage",
            "car.basic.outside_temp",
            "car.basic.gear_status",
            "car.basic.power_mode",
            "car.basic.tpms_status",
            "tire.temp_pressure.status",
            "car.basic.tirepress_warning",
            "car.basic.tiretemp_warning",
            "car.basic.bt_connect_state",
            "car.basic.bt_device_name",
    };

    public VehicleBridge(Context c) { ctx = c.getApplicationContext(); }

    /** 演示模式车速模拟（规格：无数据时演示模式可模拟）；仅 demo 开启时生效 */
    public static final String ACTION_DEMO_SPEED = "com.janeluo.launcher.action.DEMO_SPEED";

    private android.content.BroadcastReceiver demoSpeedReceiver;

    public void start() {
        client.registerDataChangeListener(KEYS, new GwmAdapterClient.DataChangeListener() {
            @Override public void onChanged(String key, String value) { onKeyValue(key, value); }
            @Override public void onChanged(String key, String value, android.os.Bundle b) { onKeyValue(key, value); }
        });
        // 演示车速模拟通道（仅演示模式；实车真实键值优先）
        if (demoSpeedReceiver == null) {
            demoSpeedReceiver = new android.content.BroadcastReceiver() {
                @Override public void onReceive(Context c, android.content.Intent i) {
                    if (!demo || !DataHub.get().demoMode()) return;
                    int speed = Math.max(0, i.getIntExtra("speed", 0));
                    VehicleState s = DataHub.get().vehicle;
                    s.hasData = true;
                    s.vehicle_speed = speed;
                    push(EventConstant.VEHICLE_CAR_SPEED);
                    push(EventConstant.VEHICLE_CAR_STATE);
                    L.i("demo speed = " + speed);
                }
            };
            try {
                ctx.registerReceiver(demoSpeedReceiver, new android.content.IntentFilter(ACTION_DEMO_SPEED));
            } catch (Throwable t) {
                L.e("register demo speed receiver", t);
            }
        }
        // 初值拉取
        String[] values = client.getData(KEYS);
        if (values != null) {
            for (int i = 0; i < keysLength() && i < values.length; i++) {
                if (values[i] != null) onKeyValue(KEYS[i], values[i]);
            }
        }
    }

    protected int keysLength() { return KEYS.length; }

    public void stop() {
        client.unregisterDataChangeListener(null);
        if (demoSpeedReceiver != null) {
            try { ctx.unregisterReceiver(demoSpeedReceiver); } catch (Throwable ignored) {}
            demoSpeedReceiver = null;
        }
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) fillDemo();
    }

    /** 键值分发（onChanged 线程 → 主线程事件推送） */
    protected void onKeyValue(String key, String value) {
        if (key == null || value == null) return;
        VehicleState s = DataHub.get().vehicle;
        try {
            switch (key) {
                case "car.basic.vehicle_speed": s.vehicle_speed = (int) parseFloat(value); push(EventConstant.VEHICLE_CAR_SPEED); break;
                case "car.basic.remain_odometer": s.remain_odometer = (int) parseFloat(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.ev_info.electric_mode_remain_odometer": s.electric_mode_remain_odometer = (int) parseFloat(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.ev_info.fuel_mode_remain_odometer": s.fuel_mode_remain_odometer = (int) parseFloat(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.ev_info.cur_battery_power_percentage": s.cur_battery_power_percentage = (int) parseFloat(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.total_odometer": s.total_odometer = (int) parseFloat(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.cur_journey_odometer": s.cur_journey_odometer = Math.round(parseFloat(value) * 10); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.avg_fuel_hundred_km_consumption": s.avg_fuel_hundred_km_consumption = parseFloat(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.ev_info.avg_ev_hundred_km_consumption": s.avg_ev_hundred_km_consumption = parseFloat(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.remain_fuel_percentage": s.remain_fuel_percentage = (int) parseFloat(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.outside_temp": s.outside_temp = Math.round(parseFloat(value)); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.gear_status": s.gear_status = value; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.power_mode": s.power_mode = (int) parseFloat(value); push(EventConstant.VEHICLE_POWER_STATE); break;
                case "car.basic.tpms_status":
                case "tire.temp_pressure.status":
                    parseTire(value); s.hasTire = true; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.tirepress_warning": s.tirepress_warning = "1".equals(value) || "true".equals(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.tiretemp_warning": s.tiretemp_warning = "1".equals(value) || "true".equals(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.bt_connect_state": s.bt_connected = "1".equals(value) || "true".equals(value); push(EventConstant.SETTING_BT_STATE); break;
                case "car.basic.bt_device_name": s.bt_device_name = value; push(EventConstant.SETTING_BT_STATE); break;
                default: break;
            }
            if (!s.hasData) { s.hasData = true; }
        } catch (Throwable t) {
            L.e("VehicleBridge parse " + key + "=" + value, t);
        }
    }

    /** 胎压值解析：tpms_status/tire.temp_pressure.status 四轮（kPa/℃） */
    protected void parseTire(String value) {
        VehicleState s = DataHub.get().vehicle;
        // 期望形如 "fl:2450,fr:2430,rl:2400,rr:2440,ftl:35,ftr:36,rrl:34,rrr:35" 或 JSON；逐 token 容错解析
        try {
            String v = value.replace("{", "").replace("}", "").replace("\"", "");
            String[] toks = v.split("[,;]");
            for (String t : toks) {
                String[] kv = t.split("[:=]");
                if (kv.length != 2) continue;
                String k = kv[0].trim().toLowerCase();
                float val = parseFloat(kv[1]);
                switch (k) {
                    case "fl": case "frontleft": s.tire_pressures[0] = val > 500 ? val / 10f : val; break;
                    case "fr": case "frontright": s.tire_pressures[1] = val > 500 ? val / 10f : val; break;
                    case "rl": case "rearleft": s.tire_pressures[2] = val > 500 ? val / 10f : val; break;
                    case "rr": case "rearright": s.tire_pressures[3] = val > 500 ? val / 10f : val; break;
                    case "ftl": case "fltemp": s.tire_temps[0] = val; break;
                    case "ftr": case "frtemp": s.tire_temps[1] = val; break;
                    case "rrl": case "rltemp": s.tire_temps[2] = val; break;
                    case "rrr": case "rrtemp": s.tire_temps[3] = val; break;
                    default: break;
                }
            }
        } catch (Throwable t) {
            L.e("parseTire " + value, t);
        }
    }

    protected void push(int eventId) { EventCenter.sendEvent(eventId); }

    protected static float parseFloat(String v) {
        if (v == null || v.isEmpty()) return 0f;
        try { return Float.parseFloat(v.trim()); } catch (NumberFormatException e) { return 0f; }
    }

    /** 当前车速（驾驶锁判定；演示态走模拟值） */
    public int currentSpeed() { return DataHub.get().vehicle.vehicle_speed; }

    /** 真实数据可用性（覆盖点：演示子类返回 false） */
    public boolean realAvailable() { return GwmAdapterClient.getInstance().isServiceConnected(); }

    /** 演示数据填充（DemoDataSource，字段名/单位与 api-inventory 一致） */
    protected void fillDemo() {
        VehicleState s = DataHub.get().vehicle;
        s.hasData = true;
        s.vehicle_speed = 0;
        s.remain_odometer = 632;
        s.electric_mode_remain_odometer = 84;
        s.fuel_mode_remain_odometer = 548;
        s.cur_battery_power_percentage = 61;
        s.total_odometer = 12368;
        s.cur_journey_odometer = 1284; // 128.4 km
        s.avg_fuel_hundred_km_consumption = 7.9f;
        s.avg_ev_hundred_km_consumption = 15.6f;
        s.remain_fuel_percentage = 55;
        s.outside_temp = 22;
        s.gear_status = "P";
        s.hasTire = true;
        s.tire_pressures = new float[]{245f, 243f, 240f, 244f};
        s.tire_temps = new float[]{35f, 36f, 34f, 35f};
        s.tirepress_warning = false; s.tiretemp_warning = false;
        push(EventConstant.VEHICLE_CAR_SPEED);
        push(EventConstant.VEHICLE_CAR_STATE);
        push(EventConstant.SETTING_BT_STATE);
    }
}
