## 상태: 1차 완료 (M7은 사용자 조치 필요), 2차 완료

재개할 때는 이 표부터 읽는다. 브랜치 `dev/plus`, 저장소 루트에서 `./gradlew testDebugUnitTest lintDebug assembleDebug`.

| 단계 | 상태 | 커밋/메모 |
|---|---|---|
| 기준선 | 완료 | upstream 0.3.0, 단위 테스트 150개 통과 (build/test-results XML 합산) |
| M0 기반 | 완료 | applicationId `kr.bbqman.kelvinscope`, 앱 이름 `Kelvinscope+`(strings 한 곳), 디버그 재생 소스 `PlaybackCamera`(src/debug) + `tools/plus/make_playback_frames.py` |
| M1 한국어 | 완료 | `values-ko`(301개+M2 8개), 언어 목록에 한국어, 스크린샷 `docs/plus/shots/m1-*`(다크/라이트/글꼴 200%/폴드 펼침 크기). 번역은 원어민 검수 전 |
| M2 측정 도구 | 완료 | 타원·사각형 합계 6개, 영역별 방사율, 이름 편집(탭), 중심 칩, 최고·최저 기본 켜짐, 온도 기록 CSV 확장. D-04…D-09. M1과 한 커밋 |
| M3 재분석 | 완료 | `MeasurementLayout`(PGM 머리말 확장), 갤러리, 리뷰 시작/종료 복원, 재내보내기 CSV 2종. D-10…D-12. 스크린샷 `docs/plus/shots/m3-*` |
| M4 LAN 뷰어 | 완료 | `LanProtocol`/`LanServer`(JDK 소켓)/`LanController`, `QrCode`(하위 에이전트, OpenCV로 복호화 확인), 웹 페이지 `assets/lan/index.html`, 보안 검토(opus) 반영. 에뮬레이터: nc·맥 헤드리스 Chrome으로 확인. D-13 |
| M5 동영상 | 완료 | `VideoRecorder`(MediaCodec Surface + MediaMuxer), 셔터 길게 누르기·설정 행, 원시 카운트 PGM 시퀀스 옵션. D-14 |
| M6 FLIR JPEG | 완료 | `FffWriter`(+테스트 8개), exiftool·fff_parse·독립 raw2temp로 왕복 검증, opus 검토 반영. D-15 |
| M7 맥 뷰어 | **실기 시험 완료: macOS에서는 불가능(원인 확정)** | 재연결 후 `--debug` 진단: 제어 요청·텔레메트리는 정상, 시동 요청 직후 커널이 인터페이스 2를 alt 1(끝점 없음)로 전환해 0x85 파이프가 사라짐(README 표, D-23). 대안: 폰 LAN 뷰어를 맥 브라우저로. 사용자 조치 불필요(카메라는 응답 중). 오프라인 테스트 10개 |
| M8 화질 | 완료 | `Smoothing`(바이큐빅·소벨·윤곽 합성, 테스트 8개), 설정 3택, 표시 전용 보증(문구·테스트). **MSX 특허 주의 D-17** |

## 재생 소스 사용법 (에뮬레이터)
`adb -s emulator-5554 shell am start -n kr.bbqman.kelvinscope/com.fluxfilament.thermalcam.MainActivity --ez playback true`
(디버그 빌드에서만 동작. 프레임: `app/src/debug/assets/playback/*.pgm`)

## 2차 (2026-11-26 사용자 추가 지시)
원문: "라디오메트릭 JPEG 지원 확인 / MSX 비슷한 윤곽선 합성, 특허를 피해서 할수 있는방법 모색 / 모바일에서 정상 작동 확인 / 옵션에 거리·습도·대기 보정 입력칸 만들기 / 맥은 잠시후 확인"

| 단계 | 상태 | 커밋/메모 |
|---|---|---|
| R3 측정 조건(거리·습도·대기·보호창) | 완료 | `AirCoefficients`(FLIR 대기 투과 모델)·`Conditions`, 설정 > 측정 조건, 카드·CSV·JPEG·재분석 반영, 독립 `raw2temp_ref.py`와 대조 테스트. D-20 |
| R1 라디오메트릭 JPEG 구조 대조 | 완료 | `docs/plus/rjpeg-compat.md`: flirimageextractor·flyr·exiftool로 4800픽셀 0.002 °C 이내 일치, 공식 JPEG 15.35 °C. EmbeddedImage·청크 크기 보강(D-21). FLIR 공식 소프트웨어 확인은 사용자 |
| R2 MSX 특허 조사·회피 | 완료 | opus 조사(`msx-patent-review.md`, 특허 16건·청구항 대조·대안 5개). 채택: 등온선 + 사진 위 등온선(가시광에서 추출 없음), 기존 윤곽선은 릴리스에서 숨김. `Contours` 테스트 6개. D-22 |
| R4 모바일 | 완료(에뮬레이터까지) | 사용자 "기본 동작 정상"을 체크리스트에 기록, 2차 확인 항목 추가. R2·R3 한국어 스크린샷(라이트/다크), monkey 300회 크래시 0·ANR 0. 이 과정에서 측정 조건 대화상자 크래시(`%` 서식 오류)를 발견·수정하고 리소스 서식 검사 테스트 추가 |

## 3차 (2026-11-26 밤, 사용자 실기 피드백: LAN 뷰어가 앱을 벗어나면 꺼짐)
| 단계 | 상태 | 커밋/메모 |
|---|---|---|
| 포그라운드 서비스·`LanHub`·알림(복사/공유/끄기)·카드 버튼·자동 종료 설정 | 완료 | D-24. 순수 로직 `LanLifecycle` 테스트 7개(상태 전이·유휴 판정·실서버 `onIdle`). 에뮬레이터: 홈·화면 꺼짐 후에도 맥 `curl` 응답, 알림 끄기 확인 |
