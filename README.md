# 轻动

一款轻量、无账号、数据只保存在本机的 Android 运动与健康指标记录应用。

![轻动主界面](show.jpg)

## 功能特性

- **运动记录**
  - 散步、跑步、骑行等运动类型选择，按目标时长记录每日运动
  - 基于 `Sensor.TYPE_STEP_COUNTER` 的实时计步，估算卡路里与运动距离
  - GPS 轨迹记录：卡尔曼滤波 + 速度/精度门限，过滤静止漂移与异常点
  - 轨迹地图回放：腾讯地图矢量 SDK，起终点合并标记、回到起点自动识别为“起终”，统一绿色轨迹线
- **健康指标跟踪**
  - 建档时只需填写姓名、性别，身高/体重等指标按需添加
  - 内置 17 项常见指标（体重、低密度脂蛋白 LDL、脂肪肝分级、血压、血糖、血脂、尿酸、腰围、体脂率等），支持单位、分级显示与好坏方向判断
  - 每次复测录入所选指标，主界面展示相对初始基线的变化
  - 「查看全部记录与趋势变化」：多指标合并趋势图（每个指标一条线，复选框控制显隐，数据点直接显示数值）
  - 复测时间线：默认展示最新与最早各 1 条，每次展开 5 条，可一键收起
- **每日提醒**
  - 使用 `AlarmManager.setAlarmClock()` 的精确提醒，全屏提醒页，支持自定义提醒音频
- **数据与隐私**
  - 无账号、无网络依赖，数据全部保存在本机 SQLite
  - 支持 JSON 备份导出 / 导入，兼容旧版本数据自动迁移

## 截图

![主界面](show.jpg)

## 下载

前往 [Releases](https://github.com/nomoneynolife/qingdong/releases) 下载最新 APK 安装即可（需 Android 8.0 及以上）。

## 构建

环境要求：JDK 17、Android SDK（compileSdk 35）。

```bash
./gradlew assembleDebug
```

APK 输出路径：`app/build/outputs/apk/debug/app-debug.apk`。可使用 `adb install -r <apk>` 安装到设备。

## 技术栈

- Java / Android 原生 View
- SQLite（`DbHelper`，当前数据库版本 4）
- 腾讯地图矢量 SDK（轨迹展示）
- 定位：`FusedLocationProvider` + 自研 `PositionFilter`（卡尔曼滤波）

## 目录结构

```
app/src/main/java/com/qingdong/fit/
├── MainActivity.java            # 主界面：今日统计、健康指标变化、快捷入口
├── OnboardingActivity.java      # 首次建档
├── MetricsActivity.java         # 更新健康指标
├── MetricsHistoryActivity.java  # 全部记录、合并趋势图、时间线
├── MetricChartView.java         # 多指标合并趋势图
├── MetricCatalog.java           # 指标目录、单位、分级与配色
├── MetricInputRows.java         # 动态指标录入行
├── WorkoutService.java          # 前台运动服务：定位、计步、计时
├── HealthMath.java              # 轨迹清洗/压缩、BMI、卡路里估算
├── PositionFilter.java          # 卡尔曼位置滤波
├── RouteMapDialog.java          # 轨迹地图弹窗
├── DbHelper.java                # SQLite 存储与 JSON 导入导出
└── ReminderScheduler.java / ReminderActivity.java  # 每日提醒
```

## 说明

- 卡路里与距离为估算值，健康指标变化以复测结果为准，不替代医疗建议。
- 数据仅保存在本机，卸载或清除应用数据前请先在「设置」中导出备份。
