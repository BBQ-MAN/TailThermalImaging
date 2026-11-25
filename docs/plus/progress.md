## 상태: 진행 중

재개할 때는 이 표부터 읽는다. 브랜치 `dev/plus`, 저장소 루트에서 `./gradlew testDebugUnitTest lintDebug assembleDebug`.

| 단계 | 상태 | 커밋/메모 |
|---|---|---|
| 기준선 | 완료 | upstream 0.3.0, 단위 테스트 150개 통과 (build/test-results XML 합산) |
| M0 기반 | 완료 | applicationId `kr.bbqman.kelvinscope`, 앱 이름 `Kelvinscope+`(strings 한 곳), 디버그 재생 소스 `PlaybackCamera`(src/debug) + `tools/plus/make_playback_frames.py` |
| M1 한국어 | 대기 | |
| M2 측정 도구 | 대기 | |
| M3 재분석 | 대기 | |
| M4 LAN 뷰어 | 대기 | |
| M5 동영상 | 대기 | |
| M6 FLIR JPEG | 대기 | |
| M7 맥 뷰어 | 대기 | |
| M8 화질 | 대기 | |

## 재생 소스 사용법 (에뮬레이터)
`adb -s emulator-5554 shell am start -n kr.bbqman.kelvinscope/com.fluxfilament.thermalcam.MainActivity --ez playback true`
(디버그 빌드에서만 동작. 프레임: `app/src/debug/assets/playback/*.pgm`)
