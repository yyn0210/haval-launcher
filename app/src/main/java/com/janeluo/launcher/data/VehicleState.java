package com.janeluo.launcher.data;

/** 车辆状态模型（VEH-03~11 键值语义；字段名对齐 car.* 键）。 */
public class VehicleState {
    public boolean hasData;
    public int vehicle_speed;                       // km/h
    /** 至少收到过一次有效车速（悬浮球无效时显示「—」而非 0）。 */
    public boolean speedValid;
    public int remain_odometer;                     // 总续航 km
    public int electric_mode_remain_odometer;       // 纯电续航 km
    public int fuel_mode_remain_odometer;           // 燃油续航 km
    public int cur_battery_power_percentage;        // SOC %
    public int total_odometer;                      // 总里程 km
    public int cur_journey_odometer;                // 小计里程 km（0.1km 精度×10）
    public float avg_fuel_hundred_km_consumption;   // L/100km
    public float avg_ev_hundred_km_consumption;     // kWh/100km
    public int remain_fuel_percentage;              // 油量 %
    public int outside_temp;                        // 外温 ℃
    public String gear_status = "";                 // 档位 P/R/N/D…
    public int power_mode;                          // 电源模式
    public boolean hasTire;                         // TPMS 能力（探测）
    public boolean hasTireData;                     // 至少一轮有效读数（Aptiv function 通路）
    public float[] tire_pressures = {Float.NaN, Float.NaN, Float.NaN, Float.NaN}; // kPa [FL,FR,RL,RR]
    public float[] tire_temps = {Float.NaN, Float.NaN, Float.NaN, Float.NaN};     // ℃
    public boolean tirepress_warning, tiretemp_warning;
    /** 最后一次收到有效胎压信号的时间（ms），0=未知；用于详情页数据新鲜度。 */
    public long tire_updated_at;
    public boolean bt_connected;
    public String bt_device_name = "";
    /** 近光灯（大灯）状态：known=false 时不参与自动深浅色判定 */
    public boolean lowBeamKnown, lowBeamOn;
    /** 夜间传感器状态（低灯不可用时的回退信号） */
    public boolean nightKnown, nightOn;
    /** 宽条逐项可用性：false 时 UI 显示「—」，不用 0 伪造 */
    public boolean outsideTempValid, remainValid, evRangeValid, fuelRangeValid;
    public boolean socValid, totalOdoValid, journeyValid, avgFuelValid, gearValid;

    public void reset() {
        hasData = false; vehicle_speed = 0; speedValid = false; remain_odometer = 0; electric_mode_remain_odometer = 0;
        fuel_mode_remain_odometer = 0; cur_battery_power_percentage = 0; total_odometer = 0;
        cur_journey_odometer = 0; avg_fuel_hundred_km_consumption = 0; avg_ev_hundred_km_consumption = 0;
        remain_fuel_percentage = 0; outside_temp = 0; gear_status = "P"; power_mode = 0;
        hasTire = false; hasTireData = false; tirepress_warning = false; tiretemp_warning = false;
        tire_updated_at = 0;
        java.util.Arrays.fill(tire_pressures, Float.NaN);
        java.util.Arrays.fill(tire_temps, Float.NaN);
        bt_connected = false; bt_device_name = "";
        lowBeamKnown = false; lowBeamOn = false; nightKnown = false; nightOn = false;
        outsideTempValid = false; remainValid = false; evRangeValid = false; fuelRangeValid = false;
        socValid = false; totalOdoValid = false; journeyValid = false; avgFuelValid = false; gearValid = false;
    }
}
