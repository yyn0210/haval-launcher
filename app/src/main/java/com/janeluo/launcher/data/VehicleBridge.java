package com.janeluo.launcher.data;

import android.content.Context;

import com.janeluo.launcher.data.adapter.AptivFunctionClient;
import com.janeluo.launcher.data.adapter.GwmAdapterClient;
import com.janeluo.launcher.util.L;
import com.janeluo.launcher.util.SpeedUnit;
import com.janeluo.launcher.util.Theme;

/**
 * 车况桥：订阅 car.* 键（VEH-03~11），维护 VehicleState 并推送事件。
 * 键不可订阅或 adapter 未连接 → 该项数据为空（由组件渲染空态），不伪造数据。
 */
public class VehicleBridge {
    protected final Context ctx;
    protected volatile boolean demo;
    private long lastSpeedLogAt;
    /**
     * 最近一次来自 Aptiv VHAL 的车速时间（uptimeMillis）。灵控球悬浮球只取这条
     * {@code VehicleActor.getSpeed()} 通路；10s 内的样本优先于 adapter 的
     * {@code car.basic.vehicle_speed}（后者是另一条 0.1km/h 总线，可能与前者打架）。
     */
    private volatile long aptivSpeedAtMs;
    private static final long APTIV_SPEED_PRIORITY_MS = 10_000L;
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
            "car.basic.low_beam_light_status",
    };

    public VehicleBridge(Context c) { ctx = c.getApplicationContext(); }

    /** 演示模式车速模拟（规格：无数据时演示模式可模拟）；仅 demo 开启时生效 */
    public static final String ACTION_DEMO_SPEED = "com.janeluo.launcher.action.DEMO_SPEED";

    private android.content.BroadcastReceiver demoSpeedReceiver;

    // ---- Aptiv function 胎压通路（实车探针结论：值可读但不主动回调 → 轮询） ----
    private final AptivFunctionClient aptiv = AptivFunctionClient.get();
    private final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean statePushScheduled;
    private final Runnable statePush = () -> {
        statePushScheduled = false;
        push(EventConstant.VEHICLE_CAR_STATE);
    };
    private final AptivFunctionClient.Listener aptivListener = this::onAptivFunction;
    private final AptivFunctionClient.VehicleListener vehicleListener = this::onAptivVehicle;
    private final AptivFunctionClient.LightListener lightListener = this::onAptivLight;
    private final AptivFunctionClient.DisplayModeListener displayModeListener = this::onDisplayMode;
    /** 车辆显示模式：自动深浅色的主信号（原桌面 SettingManager 同源） */
    private volatile boolean displayModeKnown;
    private volatile int displayModeUser = -1;
    private volatile int displayModeCurrent = -1;

    /** Aptiv 车辆信息补源开关（外温/电续航/油续航；异常时可关掉退回 adapter） */
    public static final boolean ENABLE_APTIV_VEHICLE_INFO = true;

    public void start() {
        // Aptiv function：胎压 160-167 为实车唯一可靠通路；外温/续航 1809/1801/1800 来自原桌面实车注册
        aptiv.attach(ctx);
        aptiv.register(
                AptivFunctionClient.F_TIRE_FL, AptivFunctionClient.F_TIRE_FR,
                AptivFunctionClient.F_TIRE_RL, AptivFunctionClient.F_TIRE_RR,
                AptivFunctionClient.F_TEMP_FL, AptivFunctionClient.F_TEMP_FR,
                AptivFunctionClient.F_TEMP_RL, AptivFunctionClient.F_TEMP_RR,
                AptivFunctionClient.F_LIGHT_LOW_BEAM);
        if (ENABLE_APTIV_VEHICLE_INFO) {
            aptiv.register(
                    AptivFunctionClient.F_CLUSTER_RANGE_FUEL,
                    AptivFunctionClient.F_CLUSTER_RANGE_EV,
                    AptivFunctionClient.F_CLUSTER_OUTSIDE_TEMP,
                    // 以下仅打日志，待实车标定后再上屏
                    AptivFunctionClient.F_CLUSTER_MELEAGE_TOTAL,
                    AptivFunctionClient.F_INFORMATION_SOC,
                    AptivFunctionClient.F_RE300_BATTERY_SOC);
        }
        aptiv.addListener(aptivListener);
        aptiv.setLightListener(lightListener);
        aptiv.setDisplayModeListener(displayModeListener);
        // 本车没有 com.gwm.android.adapter：车速/档位只能从 AptivCarSettingFunction 直读，
        // 否则 vehicle_speed 恒 0，DataHub.drivingLocked() 永不生效（行驶中可编辑/换壁纸）。
        aptiv.setVehicleListener(vehicleListener);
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
                    s.speedValid = true;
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
        aptiv.removeListener(aptivListener);
        aptiv.setVehicleListener(null);
        aptiv.setLightListener(null);
        aptiv.setDisplayModeListener(null);
        client.unregisterDataChangeListener(null);
        if (demoSpeedReceiver != null) {
            try { ctx.unregisterReceiver(demoSpeedReceiver); } catch (Throwable ignored) {}
            demoSpeedReceiver = null;
        }
    }

    public void setDemo(boolean d) {
        demo = d;
        if (d) {
            fillDemo();
            displayModeKnown = false;
            displayModeUser = -1;
            displayModeCurrent = -1;
            // 演示态不采用实车车灯/显示模式信号，自动深浅色回落壁纸亮度
            applyCarNight();
        }
    }

    /** 源切换/启动后主动拉取：adapter 初值 + Aptiv 最近值重放（Aptiv 只在变化时回调） */
    public void refresh() {
        String[] values = client.getData(KEYS);
        if (values != null) {
            for (int i = 0; i < keysLength() && i < values.length; i++) {
                if (values[i] != null) onKeyValue(KEYS[i], values[i]);
            }
        }
        aptiv.replay();
        aptiv.replayVehicle();
        aptiv.replayLight();
        aptiv.replayDisplayMode();
    }

    /** 键值分发（onChanged 线程 → 主线程事件推送） */
    protected void onKeyValue(String key, String value) {
        if (key == null || value == null) return;
        VehicleState s = DataHub.get().vehicle;
        try {
            switch (key) {
                case "car.basic.vehicle_speed": {
                    // adapter 该键为 0.1km/h 定点值（表显 30 多 → 300 多）。Aptiv VHAL
                    // 通路（灵控球同源）10s 内有样本时以它为准，避免两条总线互相覆盖。
                    long nowMs = android.os.SystemClock.uptimeMillis();
                    if (nowMs - aptivSpeedAtMs < APTIV_SPEED_PRIORITY_MS) {
                        if (nowMs - lastSpeedLogAt >= 2000) {
                            lastSpeedLogAt = nowMs;
                            L.i("vehicle adapter speed raw=" + value + " ignored (aptiv wins)");
                        }
                        break;
                    }
                    int kmh = SpeedUnit.adapterKmh(value);
                    s.vehicle_speed = kmh;
                    s.speedValid = true;
                    if (nowMs - lastSpeedLogAt >= 2000) {
                        lastSpeedLogAt = nowMs;
                        L.i("vehicle adapter speed raw=" + value + " -> " + kmh + "km/h");
                    }
                    push(EventConstant.VEHICLE_CAR_SPEED);
                    break;
                }
                case "car.basic.remain_odometer": s.remain_odometer = (int) parseFloat(value); s.remainValid = true; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.ev_info.electric_mode_remain_odometer": s.electric_mode_remain_odometer = (int) parseFloat(value); s.evRangeValid = true; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.ev_info.fuel_mode_remain_odometer": s.fuel_mode_remain_odometer = (int) parseFloat(value); s.fuelRangeValid = true; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.ev_info.cur_battery_power_percentage": s.cur_battery_power_percentage = (int) parseFloat(value); s.socValid = true; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.total_odometer": s.total_odometer = (int) parseFloat(value); s.totalOdoValid = true; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.cur_journey_odometer": s.cur_journey_odometer = Math.round(parseFloat(value) * 10); s.journeyValid = true; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.avg_fuel_hundred_km_consumption": s.avg_fuel_hundred_km_consumption = parseFloat(value); s.avgFuelValid = true; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.ev_info.avg_ev_hundred_km_consumption": s.avg_ev_hundred_km_consumption = parseFloat(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.remain_fuel_percentage": s.remain_fuel_percentage = (int) parseFloat(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.outside_temp": s.outside_temp = Math.round(parseFloat(value)); s.outsideTempValid = true; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.gear_status": s.gear_status = value; s.gearValid = true; push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.power_mode": s.power_mode = (int) parseFloat(value); push(EventConstant.VEHICLE_POWER_STATE); break;
                case "car.basic.tpms_status":
                case "tire.temp_pressure.status": {
                    boolean any = parseTire(value);
                    s.hasTire = true;
                    if (any) {
                        s.hasTireData = true;
                        s.tire_updated_at = System.currentTimeMillis();
                    }
                    scheduleStatePush();
                    break;
                }
                case "car.basic.tirepress_warning": s.tirepress_warning = "1".equals(value) || "true".equals(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.tiretemp_warning": s.tiretemp_warning = "1".equals(value) || "true".equals(value); push(EventConstant.VEHICLE_CAR_STATE); break;
                case "car.basic.bt_connect_state": s.bt_connected = "1".equals(value) || "true".equals(value); push(EventConstant.SETTING_BT_STATE); break;
                case "car.basic.bt_device_name": s.bt_device_name = value; push(EventConstant.SETTING_BT_STATE); break;
                case "car.basic.low_beam_light_status": {
                    // 原包协议：1=近光灯开，0=关，-1/其他=暂不可用（不要覆盖上一次有效值）
                    String v = value.trim();
                    if ("1".equals(v) || "true".equalsIgnoreCase(v) || "on".equalsIgnoreCase(v)) {
                        updateLowBeam(true);
                    } else if ("0".equals(v) || "false".equalsIgnoreCase(v) || "off".equalsIgnoreCase(v)) {
                        updateLowBeam(false);
                    }
                    break;
                }
                default: break;
            }
            if (!s.hasData) { s.hasData = true; }
        } catch (Throwable t) {
            L.e("VehicleBridge parse " + key + "=" + value, t);
        }
    }

    /**
     * 胎压值解析：tpms_status/tire.temp_pressure.status 四轮（kPa/℃）。
     * 单位容错：≥10000 视为 Pa（实车 Aptiv 原始 225090 → 225.09kPa），
     * 600~9999 视为 0.1kPa（适配 2450 → 245），其余按 kPa；范围外置 NaN。
     * @return 是否至少解析出一个有效胎压
     */
    protected boolean parseTire(String value) {
        VehicleState s = DataHub.get().vehicle;
        boolean any = false;
        // 期望形如 "fl:2450,fr:2430,rl:2400,rr:2440,ftl:35,ftr:36,rrl:34,rrr:35" 或 JSON；逐 token 容错解析
        try {
            String v = value.replace("{", "").replace("}", "").replace("\"", "");
            String[] toks = v.split("[,;]");
            boolean keyed = false;
            java.util.List<Float> plain = new java.util.ArrayList<>();
            for (String t : toks) {
                String[] kv = t.split("[:=]");
                if (kv.length != 2) {
                    float n = parseFloat(t);
                    if (n > 0) plain.add(n);
                    continue;
                }
                keyed = true;
                String k = kv[0].trim().toLowerCase();
                float raw = parseFloat(kv[1]);
                switch (k) {
                    case "fl": case "lf": case "frontleft": case "flp": {
                        float p = normalizePressure(raw);
                        s.tire_pressures[0] = p; any |= !Float.isNaN(p); break;
                    }
                    case "fr": case "rf": case "frontright": case "frp": {
                        float p = normalizePressure(raw);
                        s.tire_pressures[1] = p; any |= !Float.isNaN(p); break;
                    }
                    case "rl": case "lr": case "rearleft": case "rlp": {
                        float p = normalizePressure(raw);
                        s.tire_pressures[2] = p; any |= !Float.isNaN(p); break;
                    }
                    case "rr": case "rearright": case "rrp": {
                        float p = normalizePressure(raw);
                        s.tire_pressures[3] = p; any |= !Float.isNaN(p); break;
                    }
                    case "ftl": case "fltemp": case "flt": s.tire_temps[0] = normalizeTemp((int) raw); break;
                    case "ftr": case "frtemp": case "frt": s.tire_temps[1] = normalizeTemp((int) raw); break;
                    case "rtl": case "rltemp": case "rlt": s.tire_temps[2] = normalizeTemp((int) raw); break;
                    case "rtr": case "rrtemp": case "rrt": s.tire_temps[3] = normalizeTemp((int) raw); break;
                    default: break;
                }
            }
            // 位置式回退："2450,2430,2400,2440[,35,36,34,35]"（无键名时按 FL/FR/RL/RR 顺序）
            if (!keyed && plain.size() >= 4) {
                for (int i = 0; i < 4; i++) {
                    float p = normalizePressure(plain.get(i));
                    s.tire_pressures[i] = p;
                    any |= !Float.isNaN(p);
                }
                for (int i = 0; i < 4 && plain.size() >= 8; i++) {
                    s.tire_temps[i] = normalizeTemp(Math.round(plain.get(4 + i)));
                }
            }
        } catch (Throwable t) {
            L.e("parseTire " + value, t);
        }
        return any;
    }

    /** 车速/档位/总里程（灵控球 v9 VehicleActor.getSpeed 同源） */
    private void onAptivVehicle(int speed, int gear, int odometer) {
        if (demo) return;
        VehicleState s = DataHub.get().vehicle;
        boolean stateChanged = false;
        if (speed >= 0) {
            // 数值未变也要刷新时间戳：证明 Aptiv 通路仍在线，避免被 adapter 反超。
            aptivSpeedAtMs = android.os.SystemClock.uptimeMillis();
            s.hasData = true;
            s.speedValid = true;
            if (s.vehicle_speed != speed) {
                s.vehicle_speed = speed;
                push(EventConstant.VEHICLE_CAR_SPEED);
            }
        }
        if (gear >= 0) {
            String g = gearLabel(gear);
            if (!g.equals(s.gear_status) || !s.gearValid) {
                s.gear_status = g;
                s.gearValid = true;
                s.hasData = true;
                stateChanged = true;
            }
        }
        if (odometer >= 0 && (!s.totalOdoValid || s.total_odometer != odometer)) {
            s.total_odometer = odometer;
            s.totalOdoValid = true;
            s.hasData = true;
            stateChanged = true;
        }
        if (stateChanged) push(EventConstant.VEHICLE_CAR_STATE);
    }

    /**
     * 自动深浅色（对齐原桌面 SettingManager.getDayNightMode）：
     * 1) 车辆显示模式用户设置：0 自动 / 1 白天 / 2 夜间；
     * 2) 自动模式取 getDisplayModeCurrent()：1 白天 / 2 夜间；
     * 3) 显示模式不可用时才回退近光灯/夜间传感器，最后回落壁纸亮度。
     * 只有「实际明暗发生变化」才广播主题事件，手动浅色/深色下不打扰 UI。
     */
    private void applyCarNight() {
        VehicleState s = DataHub.get().vehicle;
        Boolean night = null;
        if (!demo) {
            if (displayModeKnown) {
                if (displayModeUser == AptivFunctionClient.DISPLAY_MODE_AUTO) {
                    if (displayModeCurrent == AptivFunctionClient.DISPLAY_MODE_DAY) night = false;
                    else if (displayModeCurrent == AptivFunctionClient.DISPLAY_MODE_NIGHT) night = true;
                } else if (displayModeUser == AptivFunctionClient.DISPLAY_MODE_DAY) {
                    night = false;
                } else if (displayModeUser == AptivFunctionClient.DISPLAY_MODE_NIGHT) {
                    night = true;
                } else if (displayModeCurrent == AptivFunctionClient.DISPLAY_MODE_DAY) {
                    // 用户设置不可读时，退而使用当前实际日/夜
                    night = false;
                } else if (displayModeCurrent == AptivFunctionClient.DISPLAY_MODE_NIGHT) {
                    night = true;
                }
            }
            if (night == null && s.lowBeamKnown) night = s.lowBeamOn;
            else if (night == null && s.nightKnown) night = s.nightOn;
        }
        boolean wasDark = Theme.isDark();
        Theme.setCarNight(night);
        if (Theme.isDark() != wasDark) {
            L.i("theme auto -> " + (Theme.isDark() ? "dark" : "light")
                    + " (display=" + displayModeKnown + "/" + displayModeUser + "/" + displayModeCurrent
                    + ", lowBeam=" + s.lowBeamKnown + "/" + s.lowBeamOn
                    + ", night=" + s.nightKnown + "/" + s.nightOn + ")");
            EventCenter.sendEvent(EventConstant.EVENT_THEME_CHANGE);
        }
    }

    /** 显示模式入口（主信号，原桌面同源）。user/current 为 -1 表示不可用。 */
    private void onDisplayMode(int user, int current) {
        if (demo) return;
        boolean known = user >= 0 || current >= 0;
        boolean changed = !displayModeKnown || displayModeUser != user || displayModeCurrent != current;
        displayModeKnown = known;
        displayModeUser = user;
        displayModeCurrent = current;
        if (changed) {
            L.i("display mode user=" + user + " current=" + current);
            applyCarNight();
        }
    }

    /** 近光灯信号入口（显示模式不可用时的兜底）。 */
    private void updateLowBeam(boolean on) {
        if (demo) return;
        VehicleState s = DataHub.get().vehicle;
        if (s.lowBeamKnown && s.lowBeamOn == on) return;
        s.lowBeamKnown = true;
        s.lowBeamOn = on;
        L.i("low beam " + (on ? "on" : "off"));
        applyCarNight();
    }

    /** Aptiv function 785（近光灯开闭）：0=关，非 0=开；只有 state=NORMAL 才采信。 */
    private void onAptivLowBeam(int value, int statePacked) {
        if (demo) return;
        int st = AptivFunctionClient.state(statePacked);
        // 该 function 在本车可能 NOT_EXIST（返回 0 + state 不可用）；未知状态不能当「关」，
        // 否则会压过 VHAL 低灯属性/夜间传感器的真实信号。
        if (st != AptivFunctionClient.STATE_NORMAL) return;
        if (value == Integer.MIN_VALUE
                || value == AptivFunctionClient.VALUE_BYTE_INVALID
                || value == AptivFunctionClient.VALUE_U16_INVALID) {
            return; // 无效时不覆盖上一次有效值
        }
        updateLowBeam(value != 0);
    }

    /** VHAL 属性入口：低灯状态 + 夜间传感器。lowBeam/night 为 0/1 或 -1（不可用）。 */
    private void onAptivLight(int lowBeam, int night) {
        if (demo) return;
        if (lowBeam >= 0) updateLowBeam(lowBeam == 1);
        if (night >= 0) {
            VehicleState s = DataHub.get().vehicle;
            if (!s.nightKnown || s.nightOn != (night == 1)) {
                s.nightKnown = true;
                s.nightOn = night == 1;
                // 低灯已知时夜间传感器不改变判定，但仍记录备用
                applyCarNight();
            }
        }
    }

    private static String gearLabel(int gear) {
        switch (gear) {
            case 0: return "P";
            case 1: return "R";
            case 2: return "N";
            case 3: return "D";
            case 4: return "M";
            default: return "—";
        }
    }

    /** Aptiv function 回调入口：胎压 + 车辆信息补源 + 候选值日志 */
    private void onAptivFunction(int id, int value, int statePacked) {
        if (id == AptivFunctionClient.F_LIGHT_LOW_BEAM) {
            onAptivLowBeam(value, statePacked);
            return;
        }
        if (id >= AptivFunctionClient.F_TIRE_FL && id <= AptivFunctionClient.F_TEMP_RR) {
            onAptivTire(id, value, statePacked);
            return;
        }
        if (ENABLE_APTIV_VEHICLE_INFO
                && (id == AptivFunctionClient.F_CLUSTER_OUTSIDE_TEMP
                || id == AptivFunctionClient.F_CLUSTER_RANGE_EV
                || id == AptivFunctionClient.F_CLUSTER_RANGE_FUEL)) {
            onAptivInfo(id, value, statePacked);
            return;
        }
        // 待标定候选（仅日志）：总里程 / SOC 两种候选
        if (id == AptivFunctionClient.F_CLUSTER_MELEAGE_TOTAL
                || id == AptivFunctionClient.F_INFORMATION_SOC
                || id == AptivFunctionClient.F_RE300_BATTERY_SOC) {
            L.i("aptiv info candidate id=" + id + " value=" + value
                    + " state=" + statePacked + " st=" + AptivFunctionClient.state(statePacked));
        }
    }

    /** 外温（1809 raw*0.5-40）/ 纯电续航（1801）/ 燃油续航（1800，均 km） */
    private void onAptivInfo(int id, int value, int statePacked) {
        int st = AptivFunctionClient.state(statePacked);
        boolean normal = statePacked < 0 || st == AptivFunctionClient.STATE_NORMAL;
        if (!normal || value == Integer.MIN_VALUE
                || value == AptivFunctionClient.VALUE_BYTE_INVALID
                || value == AptivFunctionClient.VALUE_U16_INVALID) {
            return; // 无效时不覆盖上一次有效值
        }
        VehicleState s = DataHub.get().vehicle;
        boolean changed = false;
        switch (id) {
            case AptivFunctionClient.F_CLUSTER_OUTSIDE_TEMP:
                if (value >= 0 && value <= 200) {
                    int t = Math.round(value * 0.5f - 40f);
                    if (!s.outsideTempValid || s.outside_temp != t) {
                        s.outside_temp = t;
                        s.outsideTempValid = true;
                        changed = true;
                    }
                }
                break;
            case AptivFunctionClient.F_CLUSTER_RANGE_EV:
                if (value >= 0 && value <= 2000) {
                    if (!s.evRangeValid || s.electric_mode_remain_odometer != value) {
                        s.electric_mode_remain_odometer = value;
                        s.evRangeValid = true;
                        changed = true;
                    }
                }
                break;
            case AptivFunctionClient.F_CLUSTER_RANGE_FUEL:
                if (value >= 0 && value <= 2000) {
                    if (!s.fuelRangeValid || s.fuel_mode_remain_odometer != value) {
                        s.fuel_mode_remain_odometer = value;
                        s.fuelRangeValid = true;
                        changed = true;
                    }
                }
                break;
            default:
                return;
        }
        if (changed) {
            s.hasData = true;
            L.i("aptiv info id=" + id + " raw=" + value
                    + " -> temp=" + s.outside_temp + " ev=" + s.electric_mode_remain_odometer
                    + " fuel=" + s.fuel_mode_remain_odometer);
            scheduleStatePush();
        }
    }

    /** Aptiv 胎压/胎温 function 回调（主线程） */
    private void onAptivTire(int id, int value, int statePacked) {
        if (id < AptivFunctionClient.F_TIRE_FL || id > AptivFunctionClient.F_TEMP_RR) return;
        VehicleState s = DataHub.get().vehicle;
        int st = AptivFunctionClient.state(statePacked);
        // state 未知（回调先到）时按可用处理；实车 NORMAL=64，其余（16/0/33…）视为不可用
        boolean normal = statePacked < 0 || st == AptivFunctionClient.STATE_NORMAL;
        boolean rawValid = normal
                && value != Integer.MIN_VALUE
                && value != AptivFunctionClient.VALUE_BYTE_INVALID
                && value != AptivFunctionClient.VALUE_U16_INVALID;
        s.hasTire = true;
        if (rawValid) {
            // 轮询每次回调都算「收到有效信号」，即使数值未变；断连后时间戳才会变旧
            s.tire_updated_at = System.currentTimeMillis();
        }
        if (id <= AptivFunctionClient.F_TIRE_RR) {
            int idx = id - AptivFunctionClient.F_TIRE_FL;
            float kpa = rawValid ? normalizePressure(value) : Float.NaN;
            if (!Float.isNaN(kpa)) s.hasTireData = true;
            if (same(s.tire_pressures[idx], kpa)) return;
            s.tire_pressures[idx] = kpa;
        } else {
            int idx = id - AptivFunctionClient.F_TEMP_FL;
            float temp = rawValid ? normalizeTemp(value) : Float.NaN;
            if (!Float.isNaN(temp)) s.hasTireData = true;
            if (same(s.tire_temps[idx], temp)) return;
            s.tire_temps[idx] = temp;
        }
        scheduleStatePush();
    }

    /** 原始值归一化为 kPa：Pa / 0.1kPa / kPa 三档；无法识别或超范围 → NaN */
    protected static float normalizePressure(float raw) {
        if (raw <= 0 || raw == AptivFunctionClient.VALUE_U16_INVALID) return Float.NaN;
        float kpa;
        if (raw >= 10000f) kpa = raw / 1000f;      // Pa（225090 → 225.09）
        else if (raw > 600f) kpa = raw / 10f;      // 0.1 kPa（2450 → 245）
        else kpa = raw;                             // kPa
        return (kpa >= 50f && kpa <= 500f) ? kpa : Float.NaN;
    }

    /** 胎温范围校验（℃）；-128 等字节哨兵落在此范围外 → NaN */
    protected static float normalizeTemp(int raw) {
        return (raw >= -40 && raw <= 150) ? raw : Float.NaN;
    }

    private static boolean same(float a, float b) {
        if (Float.isNaN(a) && Float.isNaN(b)) return true;
        return Math.abs(a - b) < 0.001f;
    }

    private void scheduleStatePush() {
        if (statePushScheduled) return;
        statePushScheduled = true;
        main.postDelayed(statePush, 120); // 胎压/车辆信息合并为一次 UI 刷新
    }

    protected void push(int eventId) { EventCenter.sendEvent(eventId); }

    protected static float parseFloat(String v) {
        if (v == null || v.isEmpty()) return 0f;
        try { return Float.parseFloat(v.trim()); } catch (NumberFormatException e) { return 0f; }
    }

    /** 当前车速（驾驶锁判定；演示态走模拟值） */
    public int currentSpeed() { return DataHub.get().vehicle.vehicle_speed; }

    /** 真实数据可用性（覆盖点：演示子类返回 false） */
    public boolean realAvailable() {
        return GwmAdapterClient.getInstance().isServiceConnected() || aptiv.available();
    }

    /** 演示数据填充（DemoDataSource，字段名/单位与 api-inventory 一致） */
    protected void fillDemo() {
        VehicleState s = DataHub.get().vehicle;
        s.hasData = true;
        s.vehicle_speed = 0;
        s.speedValid = true;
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
        s.outsideTempValid = true; s.remainValid = true; s.evRangeValid = true; s.fuelRangeValid = true;
        s.socValid = true; s.totalOdoValid = true; s.journeyValid = true; s.avgFuelValid = true; s.gearValid = true;
        s.hasTire = true;
        s.hasTireData = true;
        s.tire_updated_at = System.currentTimeMillis();
        s.tire_pressures = new float[]{245f, 243f, 240f, 244f};
        s.tire_temps = new float[]{35f, 36f, 34f, 35f};
        s.tirepress_warning = false; s.tiretemp_warning = false;
        s.lowBeamKnown = false; s.lowBeamOn = false;
        s.nightKnown = false; s.nightOn = false;
        push(EventConstant.VEHICLE_CAR_SPEED);
        push(EventConstant.VEHICLE_CAR_STATE);
        push(EventConstant.SETTING_BT_STATE);
    }
}
