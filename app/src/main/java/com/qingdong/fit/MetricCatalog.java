package com.qingdong.fit;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 可选健康指标目录：建档/更新指标时从这里挑选参数，每个参数带单位和类型。 */
public final class MetricCatalog {
    private MetricCatalog() {}

    public static final class Preset {
        public final String name, unit, kind;
        public Preset(String name, String unit, String kind) {
            this.name = name;
            this.unit = unit;
            this.kind = kind;
        }
        public String label() {
            return unit == null || unit.isEmpty() ? name : name + "（" + unit + "）";
        }
    }

    public static final String KIND_GRADE = "grade";
    public static final String[] GRADE_LABELS = {"正常", "轻度", "中度", "重度"};
    public static final int[] SERIES_COLORS = {
            Ui.color("#63E6BE"), Ui.color("#FFB86B"), Ui.color("#8AB4FF"), Ui.color("#FF7A7A"),
            Ui.color("#C79BFF"), Ui.color("#FFD166"), Ui.color("#4DD0E1"), Ui.color("#F48FB1"),
            Ui.color("#9BE86B"), Ui.color("#E6A15C")
    };

    public static final List<Preset> PRESETS = new ArrayList<>();
    static {
        PRESETS.add(new Preset("体重", "kg", "number"));
        PRESETS.add(new Preset("低密度脂蛋白 LDL", "mmol/L", "number"));
        PRESETS.add(new Preset("脂肪肝", "", KIND_GRADE));
        PRESETS.add(new Preset("身高", "cm", "number"));
        PRESETS.add(new Preset("年龄", "岁", "number"));
        PRESETS.add(new Preset("收缩压", "mmHg", "number"));
        PRESETS.add(new Preset("舒张压", "mmHg", "number"));
        PRESETS.add(new Preset("空腹血糖", "mmol/L", "number"));
        PRESETS.add(new Preset("糖化血红蛋白", "%", "number"));
        PRESETS.add(new Preset("总胆固醇", "mmol/L", "number"));
        PRESETS.add(new Preset("甘油三酯", "mmol/L", "number"));
        PRESETS.add(new Preset("高密度脂蛋白 HDL", "mmol/L", "number"));
        PRESETS.add(new Preset("尿酸", "μmol/L", "number"));
        PRESETS.add(new Preset("腰围", "cm", "number"));
        PRESETS.add(new Preset("体脂率", "%", "number"));
        PRESETS.add(new Preset("静息心率", "次/分", "number"));
        PRESETS.add(new Preset("血氧饱和度", "%", "number"));
    }

    public static Preset find(String name) {
        for (Preset p : PRESETS) if (p.name.equals(name)) return p;
        return null;
    }

    public static Preset presetAt(int index) {
        if (index < 0 || index >= PRESETS.size()) return null;
        return PRESETS.get(index);
    }

    public static boolean isGrade(String kind) {
        return KIND_GRADE.equals(kind);
    }

    public static String gradeLabel(int grade) {
        if (grade < 0) grade = 0;
        if (grade >= GRADE_LABELS.length) grade = GRADE_LABELS.length - 1;
        return GRADE_LABELS[grade];
    }

    /** -1：越低越好；+1：越高越好；0：中性（身高、年龄）。 */
    public static int direction(String name) {
        if (name == null) return 0;
        if (name.contains("高密度脂蛋白") || name.contains("HDL") || name.contains("血氧")) return 1;
        if (name.equals("身高") || name.equals("年龄")) return 0;
        return -1;
    }

    public static boolean isImprovement(String name, double drop, String kind) {
        if (isGrade(kind)) return drop >= 0;
        int d = direction(name);
        if (d == 0) return true;
        return d < 0 ? drop >= 0 : drop < 0;
    }

    public static boolean isNeutral(String name, String kind) {
        return !isGrade(kind) && direction(name) == 0;
    }

    public static String formatNumber(String name, double value) {
        if (Math.abs(value - Math.rint(value)) < 0.001) {
            // 整数指标（血压、心率、尿酸、身高、年龄等）不显示 .0
            String presetUnit = "";
            Preset p = find(name);
            if (p != null) presetUnit = p.unit;
            if (presetUnit.equals("岁") || presetUnit.equals("次/分") || presetUnit.equals("mmHg")
                    || presetUnit.equals("μmol/L") || presetUnit.equals("cm")) {
                return String.format(Locale.CHINA, "%.0f", value);
            }
        }
        return String.format(Locale.CHINA, "%.1f", value);
    }

    public static String formatValue(String name, String unit, String kind, double value) {
        if (isGrade(kind)) return gradeLabel((int) Math.round(value));
        String num = formatNumber(name, value);
        return unit == null || unit.isEmpty() ? num : num + " " + unit;
    }

    public static int colorAt(int index) {
        if (index < 0) index = 0;
        return SERIES_COLORS[index % SERIES_COLORS.length];
    }
}
