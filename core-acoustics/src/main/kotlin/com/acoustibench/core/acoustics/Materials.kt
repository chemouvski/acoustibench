package com.acoustibench.core.acoustics

/**
 * Representative octave-band center frequencies modeled by AcoustiBench.
 */
enum class FrequencyBand(
    val centerHz: Int,
    val label: String,
) {
    LOW_250(250, "250 Hz"),
    MID_1000(1000, "1 kHz"),
    HIGH_4000(4000, "4 kHz"),
}

/**
 * Random-incidence absorption coefficient estimates (`alpha` in `[0.0, 1.0]`) across the
 * three modeled frequency bands.
 *
 * These values represent idealized diffuse-field estimates rather than product-specific
 * laboratory reverberation-chamber certifications.
 */
data class AbsorptionSpectrum(
    val at250Hz: Double,
    val at1000Hz: Double,
    val at4000Hz: Double,
) {
    init {
        require(at250Hz.isFinite() && at250Hz in 0.0..1.0) {
            "at250Hz must be in [0.0, 1.0], got $at250Hz"
        }
        require(at1000Hz.isFinite() && at1000Hz in 0.0..1.0) {
            "at1000Hz must be in [0.0, 1.0], got $at1000Hz"
        }
        require(at4000Hz.isFinite() && at4000Hz in 0.0..1.0) {
            "at4000Hz must be in [0.0, 1.0], got $at4000Hz"
        }
    }

    fun at(band: FrequencyBand): Double =
        when (band) {
            FrequencyBand.LOW_250 -> at250Hz
            FrequencyBand.MID_1000 -> at1000Hz
            FrequencyBand.HIGH_4000 -> at4000Hz
        }

    fun broadbandAverage(): Double = (at250Hz + at1000Hz + at4000Hz) / 3.0
}

/**
 * Distinguishes room boundary construction materials from movable acoustic treatments.
 */
enum class MaterialCategory {
    SURFACE,
    TREATMENT,
}

/**
 * Acoustic material entry in [MaterialCatalog].
 */
data class AcousticMaterial(
    val id: String,
    val displayName: String,
    val category: MaterialCategory,
    val absorption: AbsorptionSpectrum,
    val scatteringEstimate: Double,
    val notes: String,
) {
    init {
        require(id.isNotBlank()) { "Material id must not be blank" }
        require(displayName.isNotBlank()) { "Material displayName must not be blank" }
        require(scatteringEstimate.isFinite() && scatteringEstimate in 0.0..1.0) {
            "scatteringEstimate must be in [0.0, 1.0], got $scatteringEstimate"
        }
    }
}

/**
 * Built-in catalog of representative architectural surfaces and acoustic treatments.
 *
 * **Estimation notice:** Absorption coefficients are textbook-inspired reference values for
 * modeling comparisons and educational simulation, not physical measurements of a specific room
 * or commercial panel.
 */
object MaterialCatalog {
    val all: List<AcousticMaterial> =
        listOf(
            // Architectural room boundary surfaces
            AcousticMaterial(
                id = "bare_concrete",
                displayName = "Bare Concrete",
                category = MaterialCategory.SURFACE,
                absorption = AbsorptionSpectrum(at250Hz = 0.01, at1000Hz = 0.02, at4000Hz = 0.03),
                scatteringEstimate = 0.05,
                notes = "Dense poured concrete or masonry; strongly reflective across all bands.",
            ),
            AcousticMaterial(
                id = "painted_drywall",
                displayName = "Painted Drywall",
                category = MaterialCategory.SURFACE,
                absorption = AbsorptionSpectrum(at250Hz = 0.10, at1000Hz = 0.04, at4000Hz = 0.07),
                scatteringEstimate = 0.08,
                notes = "Standard gypsum board on studs; slight low-frequency panel flexing.",
            ),
            AcousticMaterial(
                id = "double_glass",
                displayName = "Double-Glazed Window",
                category = MaterialCategory.SURFACE,
                absorption = AbsorptionSpectrum(at250Hz = 0.10, at1000Hz = 0.03, at4000Hz = 0.02),
                scatteringEstimate = 0.05,
                notes = "Smooth glazing; crisp specular mid/high reflections.",
            ),
            AcousticMaterial(
                id = "hardwood_floor",
                displayName = "Hardwood Floor",
                category = MaterialCategory.SURFACE,
                absorption = AbsorptionSpectrum(at250Hz = 0.11, at1000Hz = 0.07, at4000Hz = 0.07),
                scatteringEstimate = 0.10,
                notes = "Varnished timber flooring over subfloor.",
            ),
            AcousticMaterial(
                id = "carpet_heavy",
                displayName = "Heavy Carpet on Pad",
                category = MaterialCategory.SURFACE,
                absorption = AbsorptionSpectrum(at250Hz = 0.24, at1000Hz = 0.69, at4000Hz = 0.73),
                scatteringEstimate = 0.25,
                notes = "Effective high-frequency absorption; modest low-frequency damping.",
            ),
            AcousticMaterial(
                id = "acoustic_ceiling_tile",
                displayName = "Acoustic Ceiling Tile",
                category = MaterialCategory.SURFACE,
                absorption = AbsorptionSpectrum(at250Hz = 0.45, at1000Hz = 0.70, at4000Hz = 0.75),
                scatteringEstimate = 0.20,
                notes = "Suspended porous mineral-fiber ceiling tile.",
            ),
            // Acoustic treatment panels / baffles
            AcousticMaterial(
                id = "acoustic_foam_50mm",
                displayName = "50 mm Acoustic Foam",
                category = MaterialCategory.TREATMENT,
                absorption = AbsorptionSpectrum(at250Hz = 0.35, at1000Hz = 0.85, at4000Hz = 0.95),
                scatteringEstimate = 0.15,
                notes = "Open-cell polyurethane wedge foam; strongest at mid/high frequencies.",
            ),
            AcousticMaterial(
                id = "mineral_wool_100mm",
                displayName = "100 mm Mineral Wool Broadband Panel",
                category = MaterialCategory.TREATMENT,
                absorption = AbsorptionSpectrum(at250Hz = 0.75, at1000Hz = 0.95, at4000Hz = 0.95),
                scatteringEstimate = 0.20,
                notes = "Thick broadband porous absorber; strong control down into 250 Hz.",
            ),
            AcousticMaterial(
                id = "bass_trap_corner",
                displayName = "Broadband Bass Trap",
                category = MaterialCategory.TREATMENT,
                absorption = AbsorptionSpectrum(at250Hz = 0.85, at1000Hz = 0.90, at4000Hz = 0.85),
                scatteringEstimate = 0.25,
                notes = "Deep porous trap tuned for low-mid energy control.",
            ),
            AcousticMaterial(
                id = "slatted_wood_diffuser",
                displayName = "Slatted Wood Diffuser-Absorber",
                category = MaterialCategory.TREATMENT,
                absorption = AbsorptionSpectrum(at250Hz = 0.30, at1000Hz = 0.45, at4000Hz = 0.35),
                scatteringEstimate = 0.65,
                notes = "Timber slats over felt backing; moderates reflections without deadening highs.",
            ),
            AcousticMaterial(
                id = "heavy_curtain",
                displayName = "Heavy Pleated Acoustic Curtain",
                category = MaterialCategory.TREATMENT,
                absorption = AbsorptionSpectrum(at250Hz = 0.35, at1000Hz = 0.72, at4000Hz = 0.70),
                scatteringEstimate = 0.30,
                notes = "Draped heavyweight textile; useful over large window spans.",
            ),
        )

    private val byId: Map<String, AcousticMaterial> = all.associateBy { it.id }

    val surfaceMaterials: List<AcousticMaterial> =
        all.filter { it.category == MaterialCategory.SURFACE }

    val treatmentMaterials: List<AcousticMaterial> =
        all.filter { it.category == MaterialCategory.TREATMENT }

    fun findById(id: String): AcousticMaterial? = byId[id]

    fun requireById(id: String): AcousticMaterial =
        byId[id] ?: throw IllegalArgumentException("Unknown acoustic material id: '$id'")
}
