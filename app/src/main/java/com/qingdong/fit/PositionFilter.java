package com.qingdong.fit;

/**
 * 轻量二维卡尔曼滤波（位置 + 速度，共 4 个状态）。
 * 以第一次定位点为本地平面坐标原点，用经纬度差换算成米，避免纬度数值直接参与矩阵运算。
 * 作用：把 GPS 的随机抖动平滑掉，并直接拒绝与预测轨迹严重不符的跳点。
 */
public final class PositionFilter {
    private static final double M_PER_DEG_LAT = 110540.0;
    private static final double M_PER_DEG_LNG = 111320.0;

    private final double originLat;
    private final double originLng;
    private final double cosLat;

    private double x, y, vx, vy;
    private final double[][] p = new double[4][4];
    private boolean initialized;

    public PositionFilter(double lat, double lng) {
        originLat = lat;
        originLng = lng;
        cosLat = Math.cos(Math.toRadians(lat));
    }

    public boolean isInitialized() {
        return initialized;
    }

    /** 第一次测量：把当前位置作为原点，初始速度 0，位置不确定度取定位精度。 */
    public void seed(double lat, double lng, double accuracy) {
        x = toEast(lng);
        y = toNorth(lat);
        vx = 0;
        vy = 0;
        zero(p);
        double r = Math.max(3.0, accuracy);
        p[0][0] = r * r;
        p[1][1] = r * r;
        p[2][2] = 4.0;
        p[3][3] = 4.0;
        initialized = true;
    }

    /**
     * 用一次 GPS 测量更新状态。
     *
     * @return true 表示测量被接受并已更新；false 表示判定为异常跳点已丢弃。
     */
    public boolean update(double lat, double lng, double accuracy, double dtSeconds) {
        if (!initialized) {
            seed(lat, lng, accuracy);
            return true;
        }
        double dt = Math.max(0.2, Math.min(10.0, dtSeconds));
        predict(dt);

        double zx = toEast(lng);
        double zy = toNorth(lat);
        double ix = zx - x;
        double iy = zy - y;
        double innovation = Math.hypot(ix, iy);
        // 与预测位置偏差过大（短时间无法走到的距离）判定为跳点。
        double gate = Math.max(20.0, accuracy * 2.5 + Math.min(20.0, dt * 6.0));
        if (innovation > gate) return false;

        double r = Math.max(4.0, accuracy);
        double rVar = r * r;
        double s00 = p[0][0] + rVar;
        double s01 = p[0][1];
        double s10 = p[1][0];
        double s11 = p[1][1] + rVar;
        double det = s00 * s11 - s01 * s10;
        if (Math.abs(det) < 1e-9) return false;
        double i00 = s11 / det;
        double i01 = -s01 / det;
        double i10 = -s10 / det;
        double i11 = s00 / det;

        // K = P * H^T * S^-1，H 只取前两个状态。
        double[][] k = new double[4][2];
        for (int row = 0; row < 4; row++) {
            k[row][0] = p[row][0] * i00 + p[row][1] * i10;
            k[row][1] = p[row][0] * i01 + p[row][1] * i11;
        }
        x += k[0][0] * ix + k[0][1] * iy;
        y += k[1][0] * ix + k[1][1] * iy;
        vx += k[2][0] * ix + k[2][1] * iy;
        vy += k[3][0] * ix + k[3][1] * iy;

        // P = (I - K H) P
        double[][] np = new double[4][4];
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) {
                np[row][col] = p[row][col]
                        - k[row][0] * p[0][col]
                        - k[row][1] * p[1][col];
            }
        }
        for (int row = 0; row < 4; row++) {
            for (int col = 0; col < 4; col++) p[row][col] = np[row][col];
        }
        return true;
    }

    /** 人静止时冻结：速度清零，位置保持上次滤波结果，不再跟随 GPS 漂移。 */
    public void freeze() {
        vx = 0;
        vy = 0;
    }

    public double latitude() {
        return originLat + y / M_PER_DEG_LAT;
    }

    public double longitude() {
        return originLng + x / (M_PER_DEG_LNG * Math.max(0.2, cosLat));
    }

    public double speedMetersPerSecond() {
        return Math.hypot(vx, vy);
    }

    private void predict(double dt) {
        x += vx * dt;
        y += vy * dt;

        double dt2 = dt * dt;
        double dt3 = dt2 * dt;
        double dt4 = dt2 * dt2;
        double sigma2 = 0.36; // 加速度噪声方差 (m/s^2)^2，约等于步行时加速度波动
        double qPos = sigma2 * dt4 / 4.0;
        double qVel = sigma2 * dt2;
        double qCross = sigma2 * dt3 / 2.0;

        // P = F P F^T + Q
        double[][] np = new double[4][4];
        // F = [[1,0,dt,0],[0,1,0,dt],[0,0,1,0],[0,0,0,1]]
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                np[i][j] = p[i][j]
                        + (i < 2 ? p[i + 2][j] * dt : 0)
                        + (j < 2 ? p[i][j + 2] * dt : 0)
                        + (i < 2 && j < 2 ? p[i + 2][j + 2] * dt * dt : 0);
            }
        }
        np[0][0] += qPos;
        np[1][1] += qPos;
        np[2][2] += qVel;
        np[3][3] += qVel;
        np[0][2] += qCross;
        np[2][0] += qCross;
        np[1][3] += qCross;
        np[3][1] += qCross;
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) p[i][j] = np[i][j];
        }
    }

    private double toEast(double lng) {
        return (lng - originLng) * M_PER_DEG_LNG * Math.max(0.2, cosLat);
    }

    private double toNorth(double lat) {
        return (lat - originLat) * M_PER_DEG_LAT;
    }

    private static void zero(double[][] m) {
        for (double[] row : m) {
            for (int i = 0; i < row.length; i++) row[i] = 0;
        }
    }
}
