package com.s24film.camera;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.os.PerformanceHintManager;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;

import java.util.concurrent.Executor;

/** Studio implementation retaining the Hyperion listener and JNI contracts. */
public final class MagixThermalGovernor {
    public static final int MODE_AUTO = 0;
    public static final int MODE_ECO_CRYO = 2;
    public static final int MODE_MAX_APEX = 1;
    public static final int STAGE_COOL = 1;
    public static final int STAGE_CRYO = 3;
    public static final int STAGE_ICE = 0;
    public static final int STAGE_WARM = 2;
    private static final String TAG = "MagixCryoGuard";
    private PerformanceHintManager.Session adpfSession;
    private final Context appContext;
    private volatile long currentDepthNs;
    private volatile int currentEcoStride;
    private volatile int currentMaxBurst;
    private volatile long currentScopeMs;
    private volatile int currentStage;
    private volatile boolean ecoIdleEligible;
    private int gpuReportCounter;
    private volatile float lastHeadroom;
    private volatile long lastInteractionMs;
    private volatile float lastTempC;
    private long lastTempSampleMs;
    private volatile int lastThermalStatus;
    private final Listener listener;
    private boolean listenerRegistered;
    private final Executor mainExecutor;
    private final Handler mainHandler;
    private volatile int mode;
    private final PowerManager powerManager;
    private boolean started;
    private final PreviewBudget budget = new PreviewBudget();
    private final DepthPacer depthPacer;
    private long lastForecastPoll = -1;
    private boolean policySent;
    private final ThermalListener thermalListener;
    private final TickTask tickTask;
    public static final String[] MODE_NAMES = {"Auto", "Apex Max", "Eco Cool"};
    public static final String[] STAGE_NAMES = {"ICE", "COOL", "WARM", "CRYO"};

    public interface Listener {
        void onThermalPolicyUpdated(int stage, int mode, int maxLiveBurst, int ecoStride, long scopeIntervalMs, long depthIntervalNs, float tempC, float headroom);
    }

    static final class MainThreadExecutor implements Executor {
        private final Handler h;

        MainThreadExecutor(Handler h) {
            this.h = h;
        }

        @Override // java.util.concurrent.Executor
        public void execute(Runnable command) {
            if (command != null) {
                this.h.post(command);
            }
        }
    }

    static final class ThermalListener implements PowerManager.OnThermalStatusChangedListener {
        private final MagixThermalGovernor gov;

        ThermalListener(MagixThermalGovernor gov) {
            this.gov = gov;
        }

        @Override // android.os.PowerManager.OnThermalStatusChangedListener
        public void onThermalStatusChanged(int status) {
            if (!gov.started) return;
            this.gov.lastThermalStatus = status;
            this.gov.evaluateNow();
        }
    }

    static final class TickTask implements Runnable {
        private final MagixThermalGovernor gov;

        TickTask(MagixThermalGovernor gov) {
            this.gov = gov;
        }

        @Override // java.lang.Runnable
        public void run() {
            if (this.gov.started) {
                this.gov.evaluateNow();
                this.gov.mainHandler.postDelayed(this, 1500L);
            }
        }
    }

    public MagixThermalGovernor(Context context, int initialMode, Listener listener) {
        depthPacer = new DepthPacer(context);
        Handler handler = new Handler(Looper.getMainLooper());
        this.mainHandler = handler;
        this.mainExecutor = new MainThreadExecutor(handler);
        this.thermalListener = new ThermalListener(this);
        this.tickTask = new TickTask(this);
        this.started = false;
        this.listenerRegistered = false;
        this.mode = 0;
        this.currentStage = 0;
        this.currentMaxBurst = 3;
        this.currentEcoStride = 1;
        this.currentScopeMs = 260L;
        this.currentDepthNs = 66000000L;
        this.lastTempC = Float.NaN;
        this.lastHeadroom = Float.NaN;
        this.lastThermalStatus = -1;
        this.lastInteractionMs = SystemClock.elapsedRealtime();
        this.ecoIdleEligible = true;
        this.lastTempSampleMs = 0L;
        this.gpuReportCounter = 0;
        Context applicationContext = context.getApplicationContext();
        this.appContext = applicationContext;
        this.powerManager = (PowerManager) applicationContext.getSystemService("power");
        this.mode = Math.max(0, Math.min(2, initialMode));
        this.listener = listener;
        this.lastInteractionMs = SystemClock.elapsedRealtime();
    }

    public void start() {
        if (this.started) {
            return;
        }
        this.started = true;
        policySent = false;
        ecoIdleEligible = false;
        this.lastInteractionMs = SystemClock.elapsedRealtime();
        PowerManager powerManager = this.powerManager;
        if (powerManager != null && !this.listenerRegistered) {
            try {
                this.lastThermalStatus = powerManager.getCurrentThermalStatus();
                this.powerManager.addThermalStatusListener(this.mainExecutor, this.thermalListener);
                this.listenerRegistered = true;
            } catch (Throwable th) {
                Log.w(TAG, "ThermalStatusListener unavailable: " + th.getMessage());
            }
        }
        try {
            PerformanceHintManager performanceHintManager = (PerformanceHintManager) this.appContext.getSystemService(PerformanceHintManager.class);
            if (performanceHintManager != null && this.adpfSession == null) {
                this.adpfSession = performanceHintManager.createHintSession(new int[]{Process.myTid()}, 16666666L);
            }
        } catch (Throwable th2) {
            this.adpfSession = null;
        }
        evaluateNow();
        this.mainHandler.removeCallbacks(this.tickTask);
        this.mainHandler.postDelayed(this.tickTask, 1500L);
    }

    public void stop() {
        this.started = false;
        budget.pause();
        this.mainHandler.removeCallbacks(this.tickTask);
        PowerManager powerManager = this.powerManager;
        if (powerManager != null && this.listenerRegistered) {
            try {
                powerManager.removeThermalStatusListener(this.thermalListener);
            } catch (Throwable th) {
            }
            this.listenerRegistered = false;
        }
        PerformanceHintManager.Session session = this.adpfSession;
        if (session != null) {
            try {
                session.close();
            } catch (Throwable th2) {
            }
            this.adpfSession = null;
        }
    }

    public void setMode(int nextMode) {
        this.mode = Math.max(0, Math.min(2, nextMode));
        evaluateNow();
    }

    public int cycleMode() {
        setMode((this.mode + 1) % 3);
        return this.mode;
    }

    public int getMode() {
        return this.mode;
    }

    public int getStage() {
        return this.currentStage;
    }

    public int getMaxLiveBurst() {
        return this.currentMaxBurst;
    }

    public int getEcoStride() {
        return this.currentEcoStride;
    }

    public float getTempC() {
        return this.lastTempC;
    }

    public float getHeadroom() {
        return this.lastHeadroom;
    }

    public boolean isEcoIdle() {
        return this.currentEcoStride > 1;
    }

    public void notifyInteraction() {
        this.lastInteractionMs = SystemClock.elapsedRealtime();
        if (this.currentEcoStride > 1) {
            this.currentEcoStride = 1;
            depthPacer.update(currentStage,false,false);
            VulkanRenderer.nativeSetThermalPolicy(this.currentMaxBurst, 1);
            Listener listener = this.listener;
            if (listener != null) {
                listener.onThermalPolicyUpdated(this.currentStage, this.mode, this.currentMaxBurst, 1, this.currentScopeMs, this.currentDepthNs, this.lastTempC, this.lastHeadroom);
            }
        }
    }

    public void reportGpuFrameMs(float gpuMs, boolean canEcoNow) {
        this.ecoIdleEligible = canEcoNow;
        if (!canEcoNow && currentEcoStride > 1) notifyInteraction();
        if (this.adpfSession == null || gpuMs <= 0.1f) {
            return;
        }
        int i = this.gpuReportCounter + 1;
        this.gpuReportCounter = i;
        if (i % 4 == 0) {
            try {
                this.adpfSession.reportActualWorkDuration(Math.max(1000000L, Math.min(60000000L, (long) (gpuMs * 1000000.0f))));
            } catch (Throwable th) {
            }
        }
    }

    public void pushNativePolicy() {
        VulkanRenderer.nativeSetThermalPolicy(this.currentMaxBurst, this.currentEcoStride);
    }

    private void sampleBatteryTempIfNeeded(long nowMs) {
        int intExtra;
        if (lastTempSampleMs != 0 && nowMs - this.lastTempSampleMs < 4000) {
            return;
        }
        this.lastTempSampleMs = nowMs;
        try {
            Intent intentRegisterReceiver = this.appContext.registerReceiver(null, new IntentFilter("android.intent.action.BATTERY_CHANGED"));
            if (intentRegisterReceiver == null || (intExtra = intentRegisterReceiver.getIntExtra("temperature", 0)) <= 0) {
                return;
            }
            this.lastTempC = intExtra / 10.0f;
        } catch (Throwable th) {
        }
    }


    public void evaluateNow() {
        long now = SystemClock.elapsedRealtime();
        sampleBatteryTempIfNeeded(now);
        if (powerManager != null) {
            try {
                lastThermalStatus = powerManager.getCurrentThermalStatus();
            } catch (RuntimeException ignored) {
                // Keep the last listener status when polling is unavailable.
            }
            if (lastForecastPoll < 0 || now - lastForecastPoll >= 1500) {
                lastForecastPoll = now;
                try {
                    budget.sampleForecast(now, powerManager.getThermalHeadroom(5));
                } catch (RuntimeException ignored) {
                    // Forecast expires independently of battery and OS status.
                }
            }
        }
        lastHeadroom = budget.forecastAt(now);
        currentStage = budget.update(now, lastThermalStatus, lastTempC, mode,
                ecoIdleEligible, Math.max(0, now - lastInteractionMs));
        boolean send = !policySent || currentMaxBurst != budget.burst
                || currentEcoStride != budget.stride;
        currentMaxBurst = budget.burst;
        currentEcoStride = budget.stride;
        currentScopeMs = budget.scopeMs;
        currentDepthNs = budget.depthNs;
        if (send) {
            pushNativePolicy();
            policySent = true;
        }
        if (listener != null) {
            listener.onThermalPolicyUpdated(currentStage, mode, currentMaxBurst,
                    currentEcoStride, currentScopeMs, currentDepthNs, lastTempC, lastHeadroom);
            depthPacer.update(currentStage,isEcoIdle(),now-lastInteractionMs>=20000);
        }
    }
}
