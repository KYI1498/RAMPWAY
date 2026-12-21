let sdk

export function loadKakaoMaps(key) {
  if (sdk) return sdk

  sdk = new Promise((resolve, reject) => {
    const script = document.createElement('script')
    const finish = (error, maps) => {
      window.clearTimeout(timeout)
      if (error) {
        script.remove()
        sdk = undefined
        reject(error)
        return
      }
      resolve(maps)
    }
    const timeout = window.setTimeout(() => finish(new Error('Kakao Maps timed out')), 8000)

    script.src = `https://dapi.kakao.com/v2/maps/sdk.js?appkey=${encodeURIComponent(key)}&autoload=false&libraries=services`
    script.async = true
    script.onerror = () => finish(new Error('Kakao Maps could not be loaded'))
    script.onload = () => {
      const maps = window.kakao?.maps
      if (!maps?.load) {
        finish(new Error('Kakao Maps SDK is unavailable'))
        return
      }
      maps.load(() => finish(null, maps))
    }
    document.head.append(script)
  })
  return sdk
}

export function findKakaoPlace(maps, keyword) {
  return new Promise((resolve, reject) => {
    const places = new maps.services.Places()
    places.keywordSearch(keyword, (results, status) => {
      if (status !== maps.services.Status.OK || !results[0]) {
        reject(new Error('Kakao Maps place is unavailable'))
        return
      }
      resolve(new maps.LatLng(Number(results[0].y), Number(results[0].x)))
    })
  })
}
