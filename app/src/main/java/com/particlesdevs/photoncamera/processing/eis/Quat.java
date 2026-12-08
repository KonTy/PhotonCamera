package com.particlesdevs.photoncamera.processing.eis;

/** Immutable unit quaternion (w, x, y, z) used for camera orientation math. */
public final class Quat {
    public static final Quat IDENTITY = new Quat(1, 0, 0, 0);

    public final double w, x, y, z;

    public Quat(double w, double x, double y, double z) {
        this.w = w;
        this.x = x;
        this.y = y;
        this.z = z;
    }

    /** Rotation by the vector (axis * angle in radians). */
    public static Quat exp(double vx, double vy, double vz) {
        double a = Math.sqrt(vx * vx + vy * vy + vz * vz);
        if (a < 1e-12) return new Quat(1, vx * 0.5, vy * 0.5, vz * 0.5).normalized();
        double s = Math.sin(a * 0.5) / a;
        return new Quat(Math.cos(a * 0.5), vx * s, vy * s, vz * s);
    }

    /** Rotation vector (axis * angle) of the shortest rotation. */
    public double[] log() {
        double sw = w, sx = x, sy = y, sz = z;
        if (sw < 0) {
            sw = -sw;
            sx = -sx;
            sy = -sy;
            sz = -sz;
        }
        double n = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (n < 1e-12) return new double[]{2 * sx, 2 * sy, 2 * sz};
        double k = 2 * Math.atan2(n, sw) / n;
        return new double[]{sx * k, sy * k, sz * k};
    }

    public Quat mul(Quat o) {
        return new Quat(
                w * o.w - x * o.x - y * o.y - z * o.z,
                w * o.x + x * o.w + y * o.z - z * o.y,
                w * o.y - x * o.z + y * o.w + z * o.x,
                w * o.z + x * o.y - y * o.x + z * o.w);
    }

    public Quat conj() {
        return new Quat(w, -x, -y, -z);
    }

    public Quat normalized() {
        double n = Math.sqrt(w * w + x * x + y * y + z * z);
        if (n < 1e-15) return IDENTITY;
        return new Quat(w / n, x / n, y / n, z / n);
    }

    public static Quat slerp(Quat a, Quat b, double t) {
        double d = a.w * b.w + a.x * b.x + a.y * b.y + a.z * b.z;
        double bw = b.w, bx = b.x, by = b.y, bz = b.z;
        if (d < 0) {
            d = -d;
            bw = -bw;
            bx = -bx;
            by = -by;
            bz = -bz;
        }
        double ka, kb;
        if (d > 0.9995) {
            ka = 1 - t;
            kb = t;
        } else {
            double th = Math.acos(d);
            double s = Math.sin(th);
            ka = Math.sin((1 - t) * th) / s;
            kb = Math.sin(t * th) / s;
        }
        return new Quat(ka * a.w + kb * bw, ka * a.x + kb * bx, ka * a.y + kb * by, ka * a.z + kb * bz)
                .normalized();
    }

    /** Rotation angle (radians) of the rotation this quaternion represents. */
    public double angle() {
        double[] v = log();
        return Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
    }

    public double[] rotate(double vx, double vy, double vz) {
        double[] m = matrix();
        return new double[]{
                m[0] * vx + m[1] * vy + m[2] * vz,
                m[3] * vx + m[4] * vy + m[5] * vz,
                m[6] * vx + m[7] * vy + m[8] * vz};
    }

    /** Row-major 3x3 rotation matrix. */
    public double[] matrix() {
        double xx = x * x, yy = y * y, zz = z * z;
        double xy = x * y, xz = x * z, yz = y * z, wx = w * x, wy = w * y, wz = w * z;
        return new double[]{
                1 - 2 * (yy + zz), 2 * (xy - wz), 2 * (xz + wy),
                2 * (xy + wz), 1 - 2 * (xx + zz), 2 * (yz - wx),
                2 * (xz - wy), 2 * (yz + wx), 1 - 2 * (xx + yy)};
    }
}
