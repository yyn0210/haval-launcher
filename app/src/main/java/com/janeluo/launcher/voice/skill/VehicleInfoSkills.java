package com.janeluo.launcher.voice.skill;

import android.content.Context;

import com.janeluo.launcher.data.DataHub;
import com.janeluo.launcher.data.VehicleState;

import org.json.JSONObject;

/**
 * 车况技能：只读现有桥接数据，缺数据时明确播报"暂无数据"，绝不编造（A6）。
 */
public final class VehicleInfoSkills {

    public static final class Query extends Skill {
        public Query(Context c) { }

        @Override public String name() { return "query_vehicle"; }

        @Override public String description() {
            return "查询车况：tire 胎压、range 续航、fuel 油量、battery 电量、speed 车速、"
                    + "consumption 油耗、odometer 总里程。";
        }

        @Override public String parametersJson() {
            return "{\"type\":\"object\",\"properties\":{"
                    + "\"field\":{\"type\":\"string\",\"enum\":[\"tire\",\"range\",\"fuel\",\"battery\","
                    + "\"speed\",\"consumption\",\"odometer\"]}"
                    + "},\"required\":[\"field\"]}";
        }

        @Override public String execute(JSONObject a) throws Exception {
            String field = opt(a, "field", "tire");
            VehicleState v = DataHub.get().vehicle;
            if (!v.hasData && "tire".equals(field)) {
                return tire(v);
            }
            if (!v.hasData) return "暂无车况数据";
            switch (field) {
                case "tire": return tire(v);
                case "range":
                    if (!v.remainValid) return "暂无续航数据";
                    return "剩余续航" + v.remain_odometer + "公里"
                            + (v.socValid ? "，电量" + v.cur_battery_power_percentage + "%" : "");
                case "fuel":
                    if (v.remain_fuel_percentage <= 0) return "暂无油量数据";
                    return "剩余油量" + v.remain_fuel_percentage + "%";
                case "battery":
                    if (!v.socValid) return "暂无电量数据";
                    return "当前电量" + v.cur_battery_power_percentage + "%";
                case "speed":
                    return "当前车速" + v.vehicle_speed + "公里每小时";
                case "consumption":
                    if (!v.avgFuelValid) return "暂无油耗数据";
                    return "平均油耗" + round1(v.avg_fuel_hundred_km_consumption) + "升每百公里";
                case "odometer":
                    if (!v.totalOdoValid) return "暂无里程数据";
                    return "总里程" + v.total_odometer + "公里";
                default:
                    return "暂无数据";
            }
        }

        private static String tire(VehicleState v) {
            if (!v.hasTireData) return "暂无胎压数据";
            String[] pos = {"左前", "右前", "左后", "右后"};
            StringBuilder sb = new StringBuilder("胎压：");
            boolean any = false;
            for (int i = 0; i < 4; i++) {
                float kpa = v.tire_pressures[i];
                if (Float.isNaN(kpa) || kpa <= 0) continue;
                if (any) sb.append('，');
                sb.append(pos[i]).append(round1(kpa / 100f)).append("bar");
                any = true;
            }
            if (!any) return "暂无胎压数据";
            if (v.tirepress_warning) sb.append("，胎压报警");
            return sb.toString();
        }

        private static String round1(float f) {
            return String.valueOf(Math.round(f * 10f) / 10f);
        }
    }

    private VehicleInfoSkills() {}
}
