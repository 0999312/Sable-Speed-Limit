package dev.sablespeedlimit.physics;

/** 只屏蔽 uploadData 中那次质心换位。嵌套调用按线程、栈顶和对象身份匹配。 */
public final class MassShiftGuard implements AutoCloseable {
    private static final ThreadLocal<MassShiftGuard> TOP = new ThreadLocal<>();

    private final MassShiftGuard parent;
    private final Object pipeline;
    private final Object body;
    private boolean consumed;

    public MassShiftGuard(Object pipeline, Object body) {
        this.pipeline = pipeline;
        this.body = body;
        parent = TOP.get();
        TOP.set(this);
    }

    public static boolean consume(Object pipeline, Object body) {
        MassShiftGuard top = TOP.get();
        if (top == null || top.consumed || top.pipeline != pipeline || top.body != body) {
            return false;
        }
        top.consumed = true;
        return true;
    }

    @Override
    public void close() {
        if (parent == null) {
            TOP.remove();
        } else {
            TOP.set(parent);
        }
    }
}
