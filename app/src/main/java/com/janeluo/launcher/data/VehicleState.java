package com.janeluo.launcher.data;

/** 车辆状态模型（VEH-03~11 键值语义；字段名对齐 car.* 键）。 */
public class VehicleState {
    public boolean hasData;
    public int vehicle_speed;                       // km/h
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
    public float[] tire_pressures = new float[4];   // kPa [FL,FR,RL,RR]
    public float[] tire_temps = new float[4];       // ℃
    public boolean tirepress_warning, tiretemp_warning;
    public boolean bt_connected;
    public String bt_device_name = "";

    public void reset() {
        hasData = false; vehicle_speed = 0; remain_odometer = 0; electric_mode_remain_odometer = 0;
        fuel_mode_remain_odometer = 0; cur_battery_power_percentage = 0; total_odometer = 0;
        cur_journey_odometer = 0; avg_fuel_hundred_km_consumption = 0; avg_ev_hundred_km_consumption = 0;
        remain_fuel_percentage = 0; outside_temp = 0; gear_status = "P"; power_mode = 0;
        hasTire = false; tirepress_warning = false; tiretemp_warning = false;
        bt_connected = false; bt_device_name = "";
    }
}
