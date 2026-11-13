# PROJECT: VOLUMETRIC HALIDE — 2.5D Photochemical Relighting & Depth-Art Engine

**Target Platform:** Samsung Galaxy S24+ (`Exynos 2400` / `Xclipse 940` RDNA 3 GPU — Wave32 Architecture)  
**Host Engine:** `Film_camera` — C++20 / Vulkan 1.3 Non-Destructive Darkroom & 30fps Cinema Pipeline  
**Document Classification:** Product & Technical Specification  

---

## 1. Executive Architecture: Expanding the 12-Stage Pipeline to 15 Stages

To achieve physical realism that post-processing apps cannot replicate, the Volumetric Depth Engine is injected at **Stage 4.5**—strictly in **scene-referred linear ACEScg / calibrated sensor space** (`RGBA16F`), immediately after Bayer demosaicing and `S24HardwareCalibrationMaster.h` color matrixing, and **prior to** the 5-level halation pyramid (`upols_convolver.comp`) and `Master120LooksDatabase.h` sensitometric LUT evaluation.

```
[Camera2 RAW10/16 Burst + 500Hz Gyroflow IMU]
                      │
                      ▼
  ┌────────────────────────────────────────┐
  │ Stages 1–4: Existing RAW Front-End     │
  │ • Bayer Conditioning & Burst Alignment │
  │ • Wave32 demosaic.comp                 │
  │ • S24HardwareCalibrationMaster.h       │
  └───────────────────┬────────────────────┘
                      │ (Linear Scene-Referred RGBA16F)
                      ├──────────────────────────────────────────────────┐
                      │                                                  ▼
                      │                                  [Stage 5A: polyphase_fir.comp]
                      │                                  Downscale to 518×518 AHardwareBuffer
                      │                                                  │
                      │                                                  ▼
                      │                                  [Stage 5B: Async AI + Gyro Depth]
                      │                                  Depth Anything V2 Small (FP16)
                      │                                  + Burst Micro-Parallax Scale Prior
                      │                                                  │
                      ▼                                                  ▼
  ┌──────────────────────────────────────────────────────────────────────────┐
  │ Stage 5C (NEW): wave32_depth_jbu.comp                                    │
  │ • Subgroup-accelerated Joint Bilateral Upsampling (518² -> Full 12MP/50MP)│
  │ • Guided by clean linear luminance Y into R16_SFLOAT Disparity Buffer    │
  └───────────────────────────────────┬──────────────────────────────────────┘
                                      │
                                      ▼
  ┌──────────────────────────────────────────────────────────────────────────┐
  │ Stage 5D (NEW): wave32_volumetric_relight.comp                           │
  │ • 3×3 Scharr Surface Normal Reconstruction via Wave32 Subgroup Shuffles  │
  │ • Mode A: Linear Photon Relighting + Grazing Rim Shadow + Tyndall Z-Fog  │
  │ • Mode B: Pure "Depth Art" Spectral / Zone-System Silhouette Synthesis   │
  └───────────────────────────────────┬──────────────────────────────────────┘
                                      │
                                      ▼
  ┌──────────────────────────────────────────────────────────────────────────┐
  │ Stage 5E (NEW - Optional): wave32_halide_particles.comp                  │
  │ • 3D Point-Cloud Advection via Divergence-Free Curl Noise                │
  └───────────────────────────────────┬──────────────────────────────────────┘
                                      │ (Relit Linear RGBA16F with HDR > 1.0 peaks)
                                      ▼
  ┌──────────────────────────────────────────────────────────────────────────┐
  │ Stages 6–12: Existing Photochemical Back-End                             │
  │ • upols_convolver.comp (5-Level Halation Pyramid blooms virtual lights!) │
  │ • Master120LooksDatabase.h (H&D Sensitometry & Film Stock Emulation)     │
  │ • Grain Morphology (Modulated by Z-Depth & Virtual Shadow Density)       │
  │ • 10-bit HLG Cinema Video / Ultra HDR Gain-Map Still Exporter            │
  └──────────────────────────────────────────────────────────────────────────┘
```

---

## 2. Hardware Execution Budget on Exynos 2400 (Xclipse 940 RDNA 3)

The Xclipse 940 GPU executes shaders in **Wave32 (`subgroupSize = 32`)** with native dual-issue `FP16` (`f16vec4`) ALUs. By decoupling the AI depth inference rate from the rendering frame rate using our existing **500 Hz Gyroflow homography matrices**, the system hits **60 fps in the Darkroom Editor** and **30 fps in live Cinema Video**:

| Sub-Stage | Execution Target | Resolution | Precision | Latency Budget | Wave32 / Memory Optimization |
| --- | --- | --- | --- | --- | --- |
| **5A. Downscale Tap** | Xclipse 940 Compute | $518 \times 518$ | `RGBA8_UNORM` | **0.25 ms** | Piggybacks on existing `polyphase_fir.comp` into an `AHardwareBuffer` |
| **5B. Depth Inference** | LiteRT GPU / Exynos NPU | $518 \times 518$ | `FP16` / `W8A16` | **14.2 ms** *(Async)* | Runs at 30 Hz on async queue; reprojected at 60 Hz via 500 Hz Gyro homography |
| **5C. Guided Depth JBU** | Xclipse 940 (`Wave32`) | $4032 \times 3024$ (12MP) | `R16_SFLOAT` | **1.40 ms** | `8×4` workgroup (32 threads = 1 Wave32) caching $10 \times 6$ shared tile in LDS |
| **5D. Normal + Relight** | Xclipse 940 (`Wave32`) | $4032 \times 3024$ (12MP) | `RGBA16_SFLOAT` | **1.85 ms** | Zero shared-memory bank conflicts using `subgroupShuffleXor` for derivatives |
| **5E. Halide Particles** | Xclipse 940 Compute+GFX | $512 \times 512$ ($262\text{k}$ pts) | `FP16` / `FP32` | **2.10 ms** | Indirect draw (`vkCmdDrawIndirect`) with frustum + Z-slab culling |

---

## 3. Deep-Dive Mathematical & Shader Specifications

### 3.1 Wave32 Subgroup-Accelerated Surface Normals (Zero LDS Overhead)

Standard compute shaders load a $3 \times 3$ neighborhood from global memory (9 texture fetches per pixel) to compute surface normals from depth. On the Xclipse 940's Wave32 architecture, an `8 × 4` workgroup maps to a single 32-lane wave. Finite differences across neighboring lanes can be computed in registers using **`GL_KHR_shader_subgroup_quad`** (`subgroupQuadSwapHorizontal` and `subgroupQuadSwapVertical`) supplemented by boundary reads:

$$\vec{N}(u,v) = \operatorname{normalize}\begin{pmatrix} -\frac{\partial D}{\partial u} \cdot s_z \\ -\frac{\partial D}{\partial v} \cdot s_z \\ 1.0 \end{pmatrix}$$

Where $s_z \in [8.0, 30.0]$ is the user-controlled **Relief Depth Scale**.

### 3.2 Physical Sensitometric Relighting Equation (Mode A)

In `wave32_volumetric_relight.comp`, virtual lighting operates on linear scene-referred RGB $\vec{C}_{\text{raw}}$ before film curve application:

1. **Ambient Suppression (Darkroom Dimmer):**
   $$\vec{C}_{\text{ambient}} = \vec{C}_{\text{raw}} \cdot 2^{\text{EV}_{\text{ambient}}} \quad (\text{where } \text{EV}_{\text{ambient}} \in [-6.0, 0.0])$$

2. **Core Subsurface / Grazing Silhouette Mask ($\mathcal{M}_{\text{core}}$):**
   To replicate and surpass dramatic dark-limb rim effects—where the torso glows warm red-orange while angled arms and hands turn pitch-black against the mist—compute the view-normal alignment and apply a shaped power curve:
   $$\mathcal{M}_{\text{core}} = \operatorname{smoothstep}\left(\tau_{\text{cut}}, 1.0, (\max(\vec{N} \cdot \vec{V}, 0.0))^{\gamma_{\text{rim}}}\right)$$
   When $\gamma_{\text{rim}} > 2.5$, any anatomical surface curving away from the lens (forearms, jawline, shoulders) drops rapidly toward $0.0$, carving out stark graphic silhouettes inside the illuminated body.

3. **3D Volumetric Point Light + Inverse-Square Falloff:**
   $$\vec{I}_{\text{light}} = \vec{L}_{\text{color}} \cdot 2^{\text{EV}_{\text{light}}} \cdot \frac{\max(\vec{N} \cdot \vec{L}, 0.0)}{1.0 + k_d \|\vec{P}_{\text{light}} - \vec{P}_{\text{frag}}\|^2}$$

4. **Beer-Lambert Atmospheric Depth Fog (Background Mist):**
   Define optical thickness along the Z-disparity axis $D \in [0, 1]$ (where $1 = \text{near}, 0 = \text{far}$):
   $$T_{\text{fog}}(D) = \exp\left(-\sigma_{\text{fog}} \cdot (1.0 - D)^{\beta}\right)$$
   $$\vec{C}_{\text{out}} = \left(\vec{C}_{\text{ambient}} + \vec{C}_{\text{raw}} \cdot \vec{I}_{\text{light}} \cdot \mathcal{M}_{\text{core}}\right) \cdot T_{\text{fog}}(D) + \vec{C}_{\text{fog}} \cdot (1.0 - T_{\text{fog}}(D))$$

Because $\vec{C}_{\text{out}}$ is written back in `RGBA16F` with highlight peaks reaching $3.0\text{–}8.0$ in linear space, the downstream **Stage 6 (`upols_convolver.comp` 5-level halation pyramid)** automatically scatters red emulsion glow from the bright silhouette edges into the surrounding dark limbs and cyan mist.

### 3.3 Pure "Depth Art" Thermal & Spectral Emulsion Synthesis (Mode B)

When the user switches to **Depth Art Studio Mode**:

1. **High-Frequency Micro-Texture Preservation:** Extract $\delta_Y = \frac{Y_{\text{raw}}}{Y_{\text{blurred}} + \epsilon}$ from the linear sensor image so skin pores, fabric weave, and hair strands remain tactile even in pure silhouette mode.
2. **Depth-to-Exposure Mapping:** Map normalized depth $D(u,v)$ multiplied by the grazing-angle mask $\mathcal{M}_{\text{core}}$ directly into a synthetic log-exposure value $H_{\text{depth}}$:
   $$H_{\text{depth}} = D(u,v)^{\alpha} \cdot \mathcal{M}_{\text{core}} \cdot \delta_Y$$
3. **Spectral / Thermal LUT Evaluation:** Pass $H_{\text{depth}}$ into a dedicated bank of **Photochemical Depth-Art Stocks** added to `Master120LooksDatabase.h`:

| Preset ID | Code Name | Far Depth ($D \to 0$) | Mid Depth ($D \approx 0.5$) | Near Peak ($D \to 1.0$) | Downstream Halation & Grain Behavior |
|---|---|---|---|---|---|
| **`DA_01`** | **Solarized Amber** | Deep Oxide Black `#0D0200` | Cadmium Orange `#FF4500` | Overexposed Yellow `#FFF4B8` (Linear `4.5`) | Heavy 5-level red halation fringe + coarse ISO 3200 grain |
| **`DA_02`** | **Cyan Mist & Crimson Core** | Glacial Cyan Fog `#8AB8C7` | Deep Obsidian Rim `#080C11` | Glowing Vermilion `#FF2A12` (Linear `3.2`) | Inverted rim shadow ($\gamma_{\text{rim}} = 3.4$) + fine tabular grain |
| **`DA_03`** | **Kodak Aerochrome III (IR Depth)** | Prussian Blue `#0A1931` | Magenta Foliage `#B81D73` | Crimson Infrared `#FF1E42` | Optical IR bloom in `upols_convolver.comp` |
| **`DA_04`** | **Ilford Delta 3200 Zone Silhouette** | Silver Gelatin Black | Smoked Charcoal | Pure Metallic Silver (Linear `5.0`) | Extreme high-contrast monochrome silver clustering |
| **`DA_05`** | **Wong Kar-wai Neon Split** | Sodium Vapor Green `#103828` | Amber Tungsten `#D46A1E` | Hot Crimson Neon `#FF184C` | Anamorphic horizontal streak bias in halation pyramid |

---

## 4. The "Halide Particle Cloud" Engine (`wave32_halide_particles.comp`)

* **Buffer Layout (`VkBuffer` SSBO):** 262,144 particles ($512 \times 512$ strided grid). Packed 32-byte struct:
  ```cpp
  struct HalideParticle {
      half4 posAndSize;     // xyz = 3D Normalized Device Coords, w = grain cluster radius
      half4 colorAndAlpha;  // rgb = Linear relit film color, a = optical density
      half4 velocityAndAge; // xyz = 3D Curl-Noise velocity, w = phase offset
      uint32_t seed;        // Deterministic hash for film grain morphology
      uint32_t pad[3];
  };
  ```
* **3D Curl-Noise Advection:** Compute divergence-free 3D Simplex Curl Noise $\vec{v} = \nabla \times \vec{\Psi}(x, y, z, t)$ inside `wave32_halide_particles.comp`. Modulate advection speed by a **Depth Wave Threshold**.
* **Optical Bokeh Splatting:** Render particles into an intermediate `RGBA16F` buffer *before* `upols_convolver.comp`, scaling each point's radius by the Circle of Confusion:
  $$\text{CoC}(D) = A_{\text{aperture}} \cdot \frac{|D - D_{\text{focus}}|}{D}$$

---

## 5. Non-Destructive Darkroom UX & Seamless "Light Loop" Exporter

### 5.1 Darkroom Interactive 3D Light Gizmo
* **2D Drag = X/Y Placement:** Dragging across the canvas moves `lightPos.xy`.
* **Vertical Scrub Bar / Pinch = Z-Depth Plane (`lightPos.z`):** As the user scrubs the Z-depth slider from $0.0$ to $1.0$, trigger a **1 ms transient tick on the S24+ X-axis linear haptic motor** (`VibrationEffect.Composition.PRIMITIVE_LOW_TICK`) when crossing the subject's primary depth histogram peak.
* **Backlight / Silhouette Snap:** When `lightPos.z` moves *behind* the subject's depth plane ($Z_{\text{light}} < D_{\text{subject}}$), automatically flip into **Rim/Silhouette Backlight Mode**.

### 5.2 Zero-Copy 10-Bit HDR "Light Loop" Exporter
* **Lissajous 3D Orbit Trajectory:**
  $$\vec{L}(t) = \vec{L}_{\text{center}} + \begin{pmatrix} R_x \cos(2\pi t) \\ R_y \sin(2\pi t) \\ R_z \sin(4\pi t) \end{pmatrix} \quad (t \in [0, 1) \text{ across } N=180 \text{ frames})$$
* **Periodic Grain Seeding:** Deterministic cyclic seed prevents seam popping at loop boundaries.
* **Fast Offline Render Queue:** Stages 1–5C execute **once** on Frame 0. Frames $1 \dots 179$ only run Stage 5D $\to$ Stage 12 (`MediaCodec`), enabling $< 0.8\text{ s}$ export for a 3-second 60 fps 4K loop.

---

## 6. Implementation Roadmap

| Sprint | Milestone | Deliverables |
|---|---|---|
| **Sprint 1** | **Zero-Copy AI Depth + Wave32 JBU** | `DepthInferenceEngine.cpp/.h`, `shaders/wave32_depth_jbu.comp`, $518 \times 518$ tap |
| **Sprint 2** | **Sensitometric Relighting & Depth Art Shaders** | `shaders/wave32_volumetric_relight.comp`, `Master120LooksDatabase.h` updates |
| **Sprint 3** | **Darkroom 3D Gizmo & Seamless Light Loop Export** | UI Light Orb + Haptics, `LightLoopExporter.cpp` |
| **Sprint 4** | **Halide Particle Cloud & Gyro-Locked Video Relighting** | `shaders/wave32_halide_particles.comp`, 500 Hz Gyroflow coupling |
