// 1. 화면 · sceneVisualModel
import { hasVehicleModel } from './vehicleModelDefinitions.js'

export function resolveSceneVisualModel(key) {
  const normalized = typeof key === 'string' ? key.trim() : ''
  if (normalized && hasVehicleModel(normalized)) return { modelKey: normalized, issue: null }
  return {
    modelKey: 'generic_equipment',
    issue: normalized ? '정의되지 않은 외형 키' : '외형 키 없음',
  }
}
