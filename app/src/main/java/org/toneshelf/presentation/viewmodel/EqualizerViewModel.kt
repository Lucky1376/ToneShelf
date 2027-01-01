package org.toneshelf.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.toneshelf.data.equalizer.EqualizerManager
import org.toneshelf.data.equalizer.EqualizerDsp
import org.toneshelf.data.equalizer.EqualizerPreset
import org.toneshelf.data.preferences.EqualizerPreferencesRepository
import org.toneshelf.data.preferences.UserPreferencesRepository
import org.toneshelf.di.AppScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import kotlinx.serialization.json.Json
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

data class EqualizerUiState(
    val isEnabled: Boolean = false,
    val currentPreset: EqualizerPreset = EqualizerPreset.FLAT,
    val bandLevels: ImmutableList<Int> = List(10) { 0 }.toImmutableList(),
    val editingPresetName: String? = null,
    val bassBoostEnabled: Boolean = false,
    val bassBoostStrength: Float = 0f,
    val virtualizerEnabled: Boolean = false,
    val virtualizerStrength: Float = 0f,
    val loudnessEnhancerEnabled: Boolean = false,
    val loudnessEnhancerStrength: Float = 0f,
    val isBassBoostSupported: Boolean = true,
    val isVirtualizerSupported: Boolean = true,
    val isLoudnessEnhancerSupported: Boolean = true,
    val viewMode: UserPreferencesRepository.EqualizerViewMode = UserPreferencesRepository.EqualizerViewMode.SLIDERS,
    val isBassBoostDismissed: Boolean = false,
    val isVirtualizerDismissed: Boolean = false,
    val isLoudnessDismissed: Boolean = false,
    val customPresets: ImmutableList<EqualizerPreset> = persistentListOf(),
    val pinnedPresetsNames: ImmutableList<String> = persistentListOf(),
) {
    val accessiblePresets: ImmutableList<EqualizerPreset>
        get() {
            return pinnedPresetsNames.mapNotNull { name ->
                customPresets.find { it.name == name }
                    ?: EqualizerPreset.fromName(name)
            }.toImmutableList()
        }
        
    val allAvailablePresets: ImmutableList<EqualizerPreset>
        get() = (EqualizerPreset.ALL_PRESETS + customPresets).toImmutableList()
}

@HiltViewModel
class EqualizerViewModel @Inject constructor(
    private val equalizerManager: EqualizerManager,
    private val equalizerPreferencesRepository: EqualizerPreferencesRepository,
    @param:AppScope private val appScope: CoroutineScope,
) : ViewModel() {
    
    companion object {
        private const val TAG = "EqualizerViewModel"
        private const val SLIDER_PERSIST_DEBOUNCE_MS = 150L
        private val json = Json { ignoreUnknownKeys = true }
    }

    private val _uiState = MutableStateFlow(EqualizerUiState())
    val uiState: StateFlow<EqualizerUiState> = _uiState.asStateFlow()
    val soundOutput = equalizerManager.output.asStateFlow()
    val outputPresets = equalizerPreferencesRepository.outputPresets

    fun setOutputPreset(output: org.toneshelf.data.equalizer.SoundOutput, name: String?) {
        viewModelScope.launch { equalizerPreferencesRepository.setOutputPreset(output, name) }
    }

    private var persistBandLevelsJob: Job? = null
    private var persistBassBoostJob: Job? = null
    private var persistVirtualizerJob: Job? = null
    private var persistLoudnessJob: Job? = null
    @Volatile
    private var hasLoadedPreferences = false
    
    init {
        initializeEqualizer()
        observeEqualizerState()
    }

    private fun initializeEqualizer() {
        // The service normally restored already; this covers opening the screen before playback.
        viewModelScope.launch { equalizerManager.restoreFromPreferences() }
    }
    
    private fun observeEqualizerState() {
        viewModelScope.launch {
            combine(
                equalizerPreferencesRepository.equalizerEnabledFlow,
                equalizerPreferencesRepository.equalizerPresetFlow,
                equalizerPreferencesRepository.equalizerCustomBandsFlow,
                equalizerPreferencesRepository.bassBoostEnabledFlow,
                equalizerPreferencesRepository.bassBoostStrengthFlow,
                equalizerPreferencesRepository.virtualizerEnabledFlow,
                equalizerPreferencesRepository.virtualizerStrengthFlow,
                equalizerPreferencesRepository.loudnessEnhancerEnabledFlow,
                equalizerPreferencesRepository.loudnessEnhancerStrengthFlow,
                equalizerPreferencesRepository.bassBoostDismissedFlow,
                equalizerPreferencesRepository.virtualizerDismissedFlow,
                equalizerPreferencesRepository.loudnessDismissedFlow,
                equalizerPreferencesRepository.equalizerViewModeFlow,
                equalizerPreferencesRepository.customPresetsFlow,
                equalizerPreferencesRepository.pinnedPresetsFlow
            ) { values ->
                 val enabled = values[0] as Boolean
                 val presetName = values[1] as String
                 val customBands = (values[2] as? List<*>)
                     ?.mapNotNull { (it as? Number)?.toInt() }
                     ?: emptyList()
                 val bbEnabled = values[3] as Boolean
                 val bbStrength = values[4] as Int
                 val vEnabled = values[5] as Boolean
                 val vStrength = values[6] as Int
                 val lEnabled = values[7] as Boolean
                 val lStrength = values[8] as Int
                 val bbDismissed = values[9] as Boolean
                 val vDismissed = values[10] as Boolean
                 val lDismissed = values[11] as Boolean
                 val viewMode = values[12] as UserPreferencesRepository.EqualizerViewMode
                 val customPresets = (values[13] as? List<*>)?.filterIsInstance<EqualizerPreset>() ?: emptyList()
                 val pinnedPresets = (values[14] as? List<*>)?.filterIsInstance<String>() ?: emptyList()

                val currentPreset = EqualizerPreset.resolve(presetName, customBands, customPresets)

                EqualizerUiState(
                    isEnabled = enabled,
                    currentPreset = currentPreset,
                    bandLevels = (if (currentPreset.name == "custom") customBands else currentPreset.bandLevels).toImmutableList(),
                    editingPresetName = _uiState.value.editingPresetName,
                    bassBoostEnabled = bbEnabled,
                    bassBoostStrength = bbStrength.toFloat(),
                    virtualizerEnabled = vEnabled,
                    virtualizerStrength = vStrength.toFloat(),
                    loudnessEnhancerEnabled = lEnabled,
                    loudnessEnhancerStrength = lStrength.toFloat(),
                    isBassBoostDismissed = bbDismissed,
                    isVirtualizerDismissed = vDismissed,
                    isLoudnessDismissed = lDismissed,
                    viewMode = viewMode,
                    customPresets = customPresets.toImmutableList(),
                    pinnedPresetsNames = pinnedPresets.toImmutableList(),
                    isBassBoostSupported = _uiState.value.isBassBoostSupported,
                    isVirtualizerSupported = _uiState.value.isVirtualizerSupported,
                    isLoudnessEnhancerSupported = _uiState.value.isLoudnessEnhancerSupported
                )
            }.collect { newState ->
                hasLoadedPreferences = true
                _uiState.value = newState
            }
        }
    }

    fun cycleViewMode() {
        viewModelScope.launch {
            val currentMode = _uiState.value.viewMode
            val nextMode = when (currentMode) {
                UserPreferencesRepository.EqualizerViewMode.SLIDERS -> UserPreferencesRepository.EqualizerViewMode.GRAPH
                UserPreferencesRepository.EqualizerViewMode.GRAPH -> UserPreferencesRepository.EqualizerViewMode.HYBRID
                UserPreferencesRepository.EqualizerViewMode.HYBRID -> UserPreferencesRepository.EqualizerViewMode.CURVE
                UserPreferencesRepository.EqualizerViewMode.CURVE -> UserPreferencesRepository.EqualizerViewMode.SLIDERS
            }
            equalizerPreferencesRepository.setEqualizerViewMode(nextMode)
        }
    }
    
    val playlistPreset = equalizerManager.playlistPreset.asStateFlow()
    private val pendingUndo = MutableStateFlow<EqualizerUiState?>(null)
    val undo = pendingUndo.asStateFlow()
    private var lastControl: String? = null
    private var lastChange = 0L

    private fun keepEdit(control: String? = null) {
        val now = System.nanoTime() / 1_000_000L
        if (control == null || control != lastControl || now - lastChange >= 350) pendingUndo.value = uiState.value
        lastControl = control
        lastChange = now
    }

    fun compare(dry: Boolean) { equalizerManager.compareDry.value = dry }

    fun undoSound() {
        val saved = pendingUndo.value ?: return
        pendingUndo.value = null
        lastControl = null
        persistBandLevelsJob?.cancel()
        persistBassBoostJob?.cancel()
        persistVirtualizerJob?.cancel()
        persistLoudnessJob?.cancel()
        _uiState.update { it.copy(
            isEnabled = saved.isEnabled, currentPreset = saved.currentPreset, bandLevels = saved.bandLevels,
            editingPresetName = saved.editingPresetName, bassBoostEnabled = saved.bassBoostEnabled,
            bassBoostStrength = saved.bassBoostStrength, virtualizerEnabled = saved.virtualizerEnabled,
            virtualizerStrength = saved.virtualizerStrength, loudnessEnhancerEnabled = saved.loudnessEnhancerEnabled,
            loudnessEnhancerStrength = saved.loudnessEnhancerStrength
        ) }
        equalizerManager.restoreEdit(org.toneshelf.data.equalizer.AudioEffectsSettings(
            saved.isEnabled, saved.bandLevels, saved.bassBoostEnabled, saved.bassBoostStrength.toInt(),
            saved.virtualizerEnabled, saved.virtualizerStrength.toInt(), saved.loudnessEnhancerEnabled, saved.loudnessEnhancerStrength.toInt()
        ))
        persistLatestStateAsync()
    }

    fun setEnabled(enabled: Boolean) {
        keepEdit()
        equalizerManager.setEnabled(enabled)
        _uiState.update { current ->
            current.copy(isEnabled = enabled)
        }
        viewModelScope.launch {
            equalizerPreferencesRepository.setEqualizerEnabled(enabled)
        }
    }

    fun toggleEqualizer() {
        setEnabled(!_uiState.value.isEnabled)
    }
    
    fun selectPreset(preset: EqualizerPreset) {
        persistBandLevelsJob?.cancel()
        keepEdit()
        equalizerManager.applyPreset(preset)
        _uiState.update { current ->
            current.copy(
                currentPreset = preset,
                bandLevels = preset.bandLevels.toImmutableList(),
                editingPresetName = null
            )
        }
        viewModelScope.launch {
            equalizerPreferencesRepository.setEqualizerPreset(preset.name)
            if (!preset.isCustom) {
                equalizerPreferencesRepository.setEqualizerCustomBands(preset.bandLevels)
            }
        }
    }
    
    fun setBandLevel(bandIndex: Int, level: Int) {
        if (bandIndex !in _uiState.value.bandLevels.indices) return
        val clampedLevel = level.coerceIn(-15, 15)

        if (uiState.value.bandLevels[bandIndex] == clampedLevel) return
        keepEdit("band" + bandIndex)
        equalizerManager.setBandLevel(bandIndex, clampedLevel)
        val updatedBands = equalizerManager.settings.value.bandLevelsDb
        _uiState.update { current ->
            val editingName = current.editingPresetName
                ?: current.currentPreset.name.takeIf { current.currentPreset.isCustom && it != "custom" }
            current.copy(
                currentPreset = EqualizerPreset.custom(updatedBands),
                bandLevels = updatedBands.toImmutableList(),
                editingPresetName = editingName
            )
        }

        persistBandLevelsJob?.cancel()
        persistBandLevelsJob = viewModelScope.launch {
            delay(SLIDER_PERSIST_DEBOUNCE_MS)
            equalizerPreferencesRepository.setEqualizerCustomBands(updatedBands)
            equalizerPreferencesRepository.setEqualizerPreset("custom")
        }
    }
    
    fun saveCurrentAsCustomPreset(name: String) {
        viewModelScope.launch {
            val bands = equalizerManager.settings.value.bandLevelsDb
            val preset = EqualizerPreset(name, name, bands, true)
            equalizerPreferencesRepository.saveCustomPreset(preset)
            
            togglePinPreset(name)
            
            selectPreset(preset)
        }
    }
    
    fun deleteCustomPreset(preset: EqualizerPreset) {
        viewModelScope.launch {
            equalizerPreferencesRepository.deleteCustomPreset(preset.name)
            if (_uiState.value.currentPreset.name == preset.name) {
                selectPreset(EqualizerPreset.FLAT)
            }
        }
    }
    
    fun renameCustomPreset(oldName: String, newName: String) {
        if (newName.isBlank() || oldName == newName) return
        viewModelScope.launch {
            equalizerPreferencesRepository.renameCustomPreset(oldName, newName)
        }
    }
    
    fun updateCustomPresetBands(presetName: String) {
        viewModelScope.launch {
            val bands = equalizerManager.settings.value.bandLevelsDb
            equalizerPreferencesRepository.updateCustomPresetBands(presetName, bands)
            selectPreset(EqualizerPreset(presetName, presetName, bands, true))
        }
    }

    fun setBassBoostEnabled(enabled: Boolean) {
        keepEdit()
        equalizerManager.setBassBoostEnabled(enabled)
        _uiState.update { current ->
            current.copy(bassBoostEnabled = enabled)
        }
        viewModelScope.launch {
            equalizerPreferencesRepository.setBassBoostEnabled(enabled)
        }
    }
    
    fun setBassBoostStrength(strength: Int) {
        val clampedStrength = strength.coerceIn(0, 1000)
        keepEdit("BassBoost")
        equalizerManager.setBassBoostStrength(clampedStrength)
        _uiState.update { current ->
            current.copy(bassBoostStrength = clampedStrength.toFloat())
        }

        persistBassBoostJob?.cancel()
        persistBassBoostJob = viewModelScope.launch {
            delay(SLIDER_PERSIST_DEBOUNCE_MS)
            equalizerPreferencesRepository.setBassBoostStrength(clampedStrength)
        }
    }

    fun setVirtualizerEnabled(enabled: Boolean) {
        keepEdit()
        equalizerManager.setVirtualizerEnabled(enabled)
        _uiState.update { current ->
            current.copy(virtualizerEnabled = enabled)
        }
        viewModelScope.launch {
            equalizerPreferencesRepository.setVirtualizerEnabled(enabled)
        }
    }
    
    fun setVirtualizerStrength(strength: Int) {
        val clampedStrength = strength.coerceIn(0, 1000)
        keepEdit("Virtualizer")
        equalizerManager.setVirtualizerStrength(clampedStrength)
        _uiState.update { current ->
            current.copy(virtualizerStrength = clampedStrength.toFloat())
        }

        persistVirtualizerJob?.cancel()
        persistVirtualizerJob = viewModelScope.launch {
            delay(SLIDER_PERSIST_DEBOUNCE_MS)
            equalizerPreferencesRepository.setVirtualizerStrength(clampedStrength)
        }
    }

    fun setLoudnessEnhancerEnabled(enabled: Boolean) {
        keepEdit()
        equalizerManager.setLoudnessEnhancerEnabled(enabled)
        _uiState.update { current ->
            current.copy(loudnessEnhancerEnabled = enabled)
        }
        viewModelScope.launch {
            equalizerPreferencesRepository.setLoudnessEnhancerEnabled(enabled)
        }
    }

    fun setLoudnessEnhancerStrength(strength: Int) {
        val clampedStrength = strength.coerceIn(0, EqualizerDsp.MAX_LOUDNESS_MB)
        keepEdit("LoudnessEnhancer")
        equalizerManager.setLoudnessEnhancerStrength(clampedStrength)
        _uiState.update { current ->
            current.copy(loudnessEnhancerStrength = clampedStrength.toFloat())
        }

        persistLoudnessJob?.cancel()
        persistLoudnessJob = viewModelScope.launch {
            delay(SLIDER_PERSIST_DEBOUNCE_MS)
            equalizerPreferencesRepository.setLoudnessEnhancerStrength(clampedStrength)
        }
    }

    fun setBassBoostDismissed(dismissed: Boolean) {
        viewModelScope.launch {
            equalizerPreferencesRepository.setBassBoostDismissed(dismissed)
        }
    }

    fun setVirtualizerDismissed(dismissed: Boolean) {
        viewModelScope.launch {
            equalizerPreferencesRepository.setVirtualizerDismissed(dismissed)
        }
    }

    fun setLoudnessDismissed(dismissed: Boolean) {
        viewModelScope.launch {
            equalizerPreferencesRepository.setLoudnessDismissed(dismissed)
        }
    }
    
    fun updatePinnedPresetsOrder(newOrder: List<String>) {
        viewModelScope.launch {
            equalizerPreferencesRepository.setPinnedPresets(newOrder)
        }
    }
    
    fun resetPinnedPresetsToDefault() {
        viewModelScope.launch {
            val defaultOrder = EqualizerPreset.ALL_PRESETS.map { it.name }
            equalizerPreferencesRepository.setPinnedPresets(defaultOrder)
        }
    }
    
    fun togglePinPreset(presetName: String) {
        viewModelScope.launch {
            val currentPinned = _uiState.value.pinnedPresetsNames.toMutableList()
            if (currentPinned.contains(presetName)) {
                currentPinned.remove(presetName)
            } else {
                currentPinned.add(presetName)
            }
            equalizerPreferencesRepository.setPinnedPresets(currentPinned)
        }
    }
    
    private fun persistLatestStateAsync() {
        if (!hasLoadedPreferences) return
        val latest = _uiState.value
        appScope.launch {
            runCatching {
                equalizerPreferencesRepository.setEqualizerEnabled(latest.isEnabled)
                equalizerPreferencesRepository.setEqualizerPreset(latest.currentPreset.name)
                equalizerPreferencesRepository.setEqualizerCustomBands(equalizerManager.settings.value.bandLevelsDb)
                equalizerPreferencesRepository.setBassBoostEnabled(latest.bassBoostEnabled)
                equalizerPreferencesRepository.setBassBoostStrength(latest.bassBoostStrength.toInt().coerceIn(0, 1000))
                equalizerPreferencesRepository.setVirtualizerEnabled(latest.virtualizerEnabled)
                equalizerPreferencesRepository.setVirtualizerStrength(latest.virtualizerStrength.toInt().coerceIn(0, 1000))
                equalizerPreferencesRepository.setLoudnessEnhancerEnabled(latest.loudnessEnhancerEnabled)
                equalizerPreferencesRepository.setLoudnessEnhancerStrength(latest.loudnessEnhancerStrength.toInt())
            }.onFailure { error ->
                Timber.tag(TAG).w(error, "Failed to flush equalizer state during onCleared")
            }
        }
    }
    
    override fun onCleared() {
        persistBandLevelsJob?.cancel()
        persistBassBoostJob?.cancel()
        persistVirtualizerJob?.cancel()
        persistLoudnessJob?.cancel()
        persistLatestStateAsync()
        compare(false)
        super.onCleared()
        Timber.tag(TAG).d("ViewModel cleared")
    }
}
