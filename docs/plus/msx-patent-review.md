# 윤곽선 표시 모드와 MSX 계열 특허 조사

**법률 자문이 아니며 공개 배포 전 변리사 확인 필요.** 공개 자료(주로 Google Patents 페이지)를 2026-11-26에 읽고 정리한 조사 메모다. 침해 여부를 판단한 것이 아니다.

- 조사 대상: `Compositor.composeEdges` + `Smoothing.sobel` / `Smoothing.overlayEdges` (윤곽선 모드). 정렬된 가시광 JPEG → 밝기 → Sobel 기울기 → 기울기가 24~96일 때 팔레트가 입혀진 열화상 RGB를 회색 235 쪽으로 최대 70% 섞음. 입력은 `compositor.smooth()`로 bicubic 확대한 열화상이고, 시차(parallax) 보정은 사용자가 조정한다. 측정값은 원시 픽셀에서 읽는다.
- 한계: 미국 청구항 원문은 Google Patents HTML에서 직접 뽑았다. 상태와 만료일은 Google의 추정값("Anticipated/Adjusted expiration")이고 USPTO/EPO/KIPO 원부로는 확인하지 않았다. FLIR 특허 마킹 페이지(flir.com/patents)는 404여서 **어떤 특허가 MSX 제품에 실제로 쓰였는지는 FLIR 자료로 확인하지 못했다.** KR·CN 대응 특허는 청구항을 읽지 못했다.

## 1. 특허 목록

만료일 근거: 미국은 출원일(또는 가장 이른 비가출원 우선일)부터 20년이며 PTA(존속기간 조정)를 더한다. 표의 날짜는 Google Patents에 나온 값이고, 전부 **추정**이다(유지료 미납이나 터미널 디스클레이머가 있으면 더 일찍 끝날 수 있다). 상태는 Google Patents 표기 그대로 적었다.

| 번호 | 제목 / 권리자(원출원인) | 우선일 · 출원일 · 등록일 | 만료(추정) | 상태 (Google) |
|---|---|---|---|---|
| US 8,520,970 B2 | Infrared resolution and contrast enhancement with fusion / FLIR Systems AB | 2010-04-23 · 2010-04-23 · 2013-08-27 | 2032-01-20 (Adjusted) | Active, 12년차 유지료 납부 |
| US 8,565,547 B2 | 같은 제목 (CIP) / FLIR Systems AB | 2010-04-23 · 2011-05-11 · 2013-10-22 | 2030-06-06 (Adjusted) | Active, 12년차 납부 |
| US 9,171,361 B2 | 같은 제목 / FLIR Systems AB | 2010-04-23 · 2012-04-02 · 2015-10-27 | 2032-06-21 (Adjusted) | Active, 8년차 납부 |
| US 9,471,970 B2 | 같은 제목 | 2010-04-23 · 2015-10-23 · 2016-10-18 | 2030-04-23 (Anticipated) | Active, 8년차 납부 |
| US 10,249,032 B2 | 같은 제목 | 2010-04-23 · 2016-09-15 · 2019-04-02 | 2030-09-30 (Adjusted) | Active, 4년차 납부 |
| US 11,514,563 B2 | 같은 제목 | 2010-04-23 · 2019-04-01 · 2022-11-29 | 2030-09-18 (Adjusted) | Active, 4년차 납부 |
| US 12,518,348 B2 | 같은 제목 | 2010-04-23 · 2022-11-28 · 2026-01-06 | 2030-04-23 (Anticipated) | Active |
| EP 2 381 417 B1 | 같은 제목 | 2010-04-23 · 2011-04-21 · 2012-10-24 | 2031-04-21 (출원+20년) | Active (국가별 유지 여부는 확인 못 함) |
| KR 10-1773887 B1 | 같은 제목 (한국) | 2010-04-23 · 2011-04-21 · 2017-09-12 | 2031-04-21 (Anticipated) | Active. **청구항은 확인 못 함** |
| US 8,749,635 B2 | Infrared camera systems and methods for dual sensor applications / FLIR Systems Inc | 2009-06-03 · 2009-06-03 · 2014-06-10 | 2032-12-28 (Adjusted) | Active, 12년차 납부 |
| US 9,635,285 B2 | Infrared imaging enhancement with fusion / FLIR Systems Inc | 2009-03-02 · 2013-12-21 · 2017-04-25 | — | **Expired - Fee Related** |
| US 10,694,101 B2 | Contrast-enhanced combined image generation / FLIR Systems AB | 2015-06-15 · 2017-12-14 · 2020-06-23 | 2037-03-05 (Adjusted) | Active, 4년차 납부 |
| US 9,990,730 B2 | Visible light image with edge marking for enhancing IR imagery / **Fluke** | 2014-03-21 · 2014-03-21 · 2018-06-05 | 2034-09-29 (Adjusted) | Active |
| US 10,366,496 B2 | 같은 제목 / Fluke | 2014-03-21 · 2018-05-10 · 2019-07-30 | 2034-03-21 (Anticipated) | Active |
| US 10,726,559 B2 | 같은 제목 / Fluke | 2014-03-21 · 2019-06-28 · 2020-07-28 | 2034-03-21 (Anticipated) | Active |
| US 10,152,811 B2 | Edge enhancement for thermal-visible combined images and cameras / Fluke | 2015-08-27 · 2015-08-27 · 2018-12-11 | 2035-11-12 (Adjusted) | Active |

같은 우선일(2010-04-23)을 쓰지만 주제가 다른 US 10,110,833(하이브리드 센서), US 11,070,747(FPA 구조), US 2013/0300875 A1(왜곡 보정, Abandoned)은 표시 모드와 관계가 없어 뺐다.

## 2. 독립 청구항 핵심 요소 (원문 인용)

- **US 8,520,970 cl.1** (cl.7/13/18도 같은 요소): "(A) capturing a visual image … by a visual image sensor; (B) capturing an IR image … by an IR image sensor; (C) altering at least one of a resolution of said visual image and a resolution of said IR image; (D) high pass filtering said visual image to extract pixel data representing contours and/or edges …, wherein the contours and/or edges include those pixels of the visual image that correspond to no or low contrast portions in pixels of the IR image; (E) low pass filtering said IR image to reduce noise in the IR image and/or smooth the IR image; and (F) combining, by a processor, luminance information of the extracted pixel data with luminance information of corresponding pixels in the IR image to augment the IR image with the contours and/or edges …, (G) wherein the augmented IR image comprises temperature information that is unaltered by the combining."
- **US 8,565,547 cl.1** / **US 9,171,361 cl.1**: 위의 A, B, F, G와 같고, D 대신 "extracting, from the visual image, pixel data representing high spatial frequency content …, wherein the high spatial frequency content includes contours and/or edges that show no or low contrast in the IR image"이다. C(해상도 변경)와 E(저역 필터)는 **없다**. 9,171,361은 여기에 "for a portion of said IR image"가 붙는다.
- **US 9,471,970 cl.11**: "(A) receiving an infrared (IR) image representing a scene by colors or greyscale levels according to temperature; (B) receiving a visual image …; (C) locating contours and/or edges from the visual image …; (D) modifying a luminance component of the IR image based on the image data representing the located contours and/or edges …, (E) wherein the colors or the greyscale levels representing the scene for at least a portion of the IR image are unaltered by the modifying." (cl.1은 같은 내용의 장치 청구항)
- **US 10,249,032 cl.9**: IR·가시광 수신, "aligning the IR image with the visual image, wherein the aligning compensates for a parallax and/or pointing errors caused by optical axes … located at a distance and an angle", "locating contours and/or edges from the visual image", "modifying the IR image based on the image data representing the located contours and/or edges". 색이 그대로 남아야 한다는 조건은 **없다**.
- **US 11,514,563 cl.1/14**, **US 12,518,348 cl.11**: 고주파 성분과 IR 휘도로 결합 영상을 만들고, "add high frequency noise to the combined image"를 한다. **US 12,518,348 cl.1/12**는 "low-pass filter the IR image" 단계와 "color components of the combined image are based only on the color components of the [low-pass filtered] IR image"를 요구한다(cl.12는 "up-sampling the IR image"도 요구).
- **EP 2 381 417 B1 cl.1**: "the second image is an infrared, IR, image represented in different colors from a palette according to temperature … combining a luminance component of the extracted high spatial frequency content … with a luminance component of said IR image to generate a combined image comprising **the unaltered color components of the IR image** and having an increased contrast".
- **US 8,749,635 cl.1**: "a control component adapted to receive a user input corresponding to a user selected control parameter; a processing component adapted to extract a luminance part from the captured visible light image, extract a luminance part from the captured infrared image, scale the luminance parts based on the control parameter, and merge the scaled luminance parts".
- **US 10,694,101 cl.1/11/20**: "determining a blending measure indicating the quality of …" 영상. cl.1/11은 이 측정을 "estimated distance … and a focusing distance"로 정한다.
- **Fluke US 9,990,730 cl.1/9/20**, **US 10,726,559 cl.1**, **US 10,366,496 cl.1**: 윤곽 화소가 "include a predetermined color that is independent of the received VL and IR image data and **do not include IR image data**".
- **Fluke US 10,366,496 cl.10**(handheld camera)과 **US 10,726,559 cl.12**(thermal imaging system): "pixels that correspond to detected edges in the visible light image data include a predetermined color …; and pixels that do not correspond to edges … include infrared image data". **IR을 빼야 한다는 조건이 없다.**
- **Fluke US 10,152,811 cl.1/25**: "edge factor value … representative of the strength of an edge", "combine the edge factor value … with an edge midscale value … corresponding to a specific color" → modified VL → "combine … with … IR image data".

## 3. 현재 윤곽선 모드 요소별 대조

| 청구항 요소 | 판단 | 이유 (한 줄) |
|---|---|---|
| 8,520,970 A·B (가시광·IR 촬영) | 해당 | FLIR ONE의 두 센서 영상을 쓴다(촬영 주체가 앱인지 기기인지는 불명). |
| 8,520,970 C (해상도 변경) | 해당 | JPEG를 열화상 격자 크기로 그리고, 열화상은 bicubic으로 확대한다. |
| 8,520,970 D (high pass로 윤곽 추출) | 해당 가능성 높음 | Sobel은 미분(고역 통과 성격) 연산자다. "IR에서 대비가 낮은 화소를 포함"은 별도로 고르지 않지만 결과에 포함된다. |
| 8,520,970 E (IR 저역 필터) | 불명 | Catmull-Rom 확대가 "smooth"에 해당하는지 문구만으로는 판단하기 어렵다. 끄면 이 요소는 확실히 없다. |
| 8,520,970 F (휘도 정보 결합) | 해당 가능성 높음 | 기울기 크기에 따라 화소를 밝게 하므로 휘도가 바뀐다. RGB에서 섞은 것이 "luminance information … combining"인지는 해석 문제로 남는다. |
| 8,520,970 G / 8,565,547·9,171,361 G (온도 정보 불변) | 해당 가능성 | 측정은 원시 픽셀에서 한다. 표시 색 변경을 "temperature information 변경"으로 볼지는 불명이다. |
| 8,565,547 / 9,171,361 전체 | 해당 가능성 높음 | C·E가 없는 넓은 청구항이라 회피 여지가 적다. |
| 9,471,970 A (색/회색조로 표현된 IR 영상) | 해당 | **팔레트가 입혀진 표시 색을 대상으로 한다고 명시**한다. "표시 색에 섞으니 다르다"는 논거는 이 청구항에는 통하지 않는다. |
| 9,471,970 C·D (윤곽 찾기 → IR 휘도 성분 수정) | 해당 가능성 높음 | 윤곽 위치에서 밝기를 올린다. 이때 채도도 함께 낮아진다. |
| 9,471,970 E (적어도 일부에서 색 불변) | 해당 | 문턱 아래 화소는 그대로다. "at least a portion"이라 충족된다. |
| 10,249,032 정렬·시차 보정 + 윤곽 + IR 수정 | 해당 가능성 높음 | 앱에 사용자 시차 보정(`parallax`, `parallaxY`)이 있다. 수동 보정이 "compensates for a parallax"인지는 불명이다. |
| 11,514,563 / 12,518,348 cl.11 "add high frequency noise" | 해당 안 함 | 잡음을 더하지 않는다. |
| 12,518,348 cl.1/12 "색 성분이 IR 색 성분에만 기반" | 불명 | 회색 쪽으로 섞으면 색 성분이 (1−a)배가 되고, a는 가시광에서 나온다. |
| EP 2 381 417 cl.1 "unaltered color components" | 해당 안 할 여지 있음 | 회색으로 섞으면 윤곽 화소의 채도(Cb/Cr)가 바뀐다. 그러나 균등론 위험이 있고, EP는 유럽에서 배포할 때만 문제가 된다. |
| 8,749,635 사용자 제어 변수로 두 휘도를 스케일 | 해당 안 함 (윤곽 모드) | 윤곽 강도는 고정값이고, IR 휘도를 따로 뽑아 스케일하지 않는다. |
| 10,694,101 거리·초점 기반 blending measure | 해당 안 함 | 그런 측정이 없다. |
| Fluke 9,990,730 / 10,366,496 cl.1 / 10,726,559 cl.1 "IR 데이터 미포함" | 해당 안 함 | 최대 70%만 섞으므로 IR 색이 30% 이상 남는다. **strength를 1.0으로 올리면 해당할 수 있다.** |
| Fluke 10,366,496 cl.10 / 10,726,559 cl.12 "윤곽 화소가 정해진 색 포함" | 불명 (주의) | 회색 235를 섞은 색이 "include a predetermined color"인지 해석이 필요하다. 장치/시스템 청구항이라 앱은 간접침해 쟁점이 된다. |
| Fluke 10,152,811 edge factor + midscale 색 | 불명 | out=(1−a)·IR+a·235는 "midscale 색과 결합한 수정 VL을 IR과 결합"하는 구조와 수식상 비슷하다. |

**소결:** 현재 모드는 US 8,565,547, 9,171,361, 9,471,970, 10,249,032의 요소 대부분과 겹쳐 보인다. "팔레트 색에 섞는다"는 차이는 9,471,970의 문구("IR image representing a scene by colors")로는 회피 근거가 되지 못한다. 차이가 되는 곳은 EP의 "unaltered color components"와 12,518,348의 "only" 정도이고, 그것도 불확실하다.

## 4. 회피 대안

| 안 | 내용 | 화질 | 구현 난이도 | 회피 근거 (없는 요소) | 남는 위험 |
|---|---|---|---|---|---|
| (a) 열화상 자체 기반 | 원시 80×60 온도에서 엣지 보존 확대(기존 bicubic + 선택적 샤프닝)와 **등온선/등고선**(marching squares, 원시 온도로 계산), 온도 기울기 윤곽 | 장면 형체는 가시광만 못하지만 열 경계는 정확하다 | 작음: 등온선 약 100줄, 기존 `Smoothing` 재사용 | 가시광을 쓰지 않으므로 위 모든 FLIR·Fluke 청구항의 "visual image" 요소가 없다 | 열화상 단독 처리나 등온선 표시 특허는 이번에 조사하지 않았다(확인 못 함). 등온선은 오래 쓰인 기법이다. |
| (b) 나란히 보기 / PiP / 단순 알파 혼합 | 두 영상을 따로 또는 겹쳐 보여 준다. 알파 `Blend`는 이미 있다 | 윤곽 강조가 없다. 혼합은 흐릿하다 | 거의 0 (나란히 보기·PiP는 화면 배치만) | 윤곽/고주파 추출 요소가 없다 | 8,749,635는 "사용자 변수로 두 영상의 **휘도부를 추출·스케일·병합**"을 청구한다. RGB 알파 혼합은 휘도를 따로 뽑지 않지만 해석 위험이 남는다(불명). 혼합을 다룬 9,635,285는 만료됐다. 다른 Fluke 혼합·PiP 특허는 확인 못 함. |
| (c) 가시광 윤곽을 벡터 선 레이어로 | 열화상 비트맵은 건드리지 않고 별도 View에 선을 그린다 | 현재와 비슷하다 | 중간: 윤곽 추적과 경로화 150줄 이상 | FLIR 계열의 "IR 영상 휘도 수정/결합"을 문언상 피한다는 주장은 가능하다(IR 데이터 자체는 그대로) | **위험이 크다.** 화면에서는 같은 효과라 균등론 다툼이 생길 수 있다. 무엇보다 고정색 선이 윤곽 화소를 덮으면 Fluke 9,990,730·10,366,496·10,726,559의 "predetermined color, not including IR data"에 **오히려 정면으로** 들어맞는다(만료 추정 2034). 권하지 않는다. |
| (d) 수동 정렬한 사진 위에 열 등온선만 | 가시광 사진은 그대로 두고, 원시 온도에서 계산한 등온선과 값 라벨만 기존 parallax 정렬로 겹친다 | 장면 식별이 쉽고 온도 경계도 정확하다 | 작음~중간: 등온선 약 100줄 + 기존 `visibleMatrix` 재사용 | 가시광에서 윤곽이나 고주파를 **추출하지 않는다**. 모든 청구항의 핵심 요소(VL edge/HF 추출)가 없다. IR 영상의 휘도도 수정하지 않는다 | "열 등온선을 가시광 위에 표시"하는 다른 특허(예: 경보색 오버레이)는 확인 못 함. 10,249,032의 정렬 요소만으로는 침해가 성립하지 않는다(윤곽 요소가 필요). |
| (e) 현 모드 유지하되 제한 | 2032년(9,171,361 추정 만료)까지 기본 꺼짐, 또는 미국·유럽·한국 배포본에서 제외 | 그대로 | 작음 | 회피가 아니라 노출을 줄이는 방법이다 | 오픈소스(GPL) 배포라 지역 제한이 사실상 어렵다. |

## 5. 권고

1. **(d) 수동 정렬 사진 + 원시 데이터 등온선**을 1순위로 권한다. 이번에 읽은 모든 독립 청구항(FLIR 8,520,970 계열, EP, Fluke 3건)의 공통 핵심 요소인 "가시광 영상에서 윤곽/고주파를 찾아 IR에 반영"이 구조적으로 없다. 기존 정렬 코드도 재사용할 수 있다.
2. **(a) 열화상 단독 등온선/엣지 보존 확대**를 함께 권한다. 가시광을 전혀 쓰지 않아 근거가 가장 단순하고, (d)와 등온선 코드를 공유한다.
3. 현재 윤곽선 모드는 공개 배포 전에 빼거나 기본 꺼짐으로 두고 변리사 검토를 받는 것이 좋다. **(c) 벡터 외곽선은 Fluke 특허와 더 가까워지므로 피한다.** 기존 알파 `Blend`는 위험이 낮아 보이지만 8,749,635 해석은 변리사에게 확인을 받는다.

## 출처

- https://patents.google.com/patent/US8520970B2/en
- https://patents.google.com/patent/US8565547B2/en
- https://patents.google.com/patent/US9171361B2/en
- https://patents.google.com/patent/US9471970B2/en
- https://patents.google.com/patent/US10249032B2/en
- https://patents.google.com/patent/US11514563B2/en
- https://patents.google.com/patent/US12518348B2/en
- https://patents.google.com/patent/EP2381417B1/en
- https://patents.google.com/patent/KR101773887B1/en
- https://patents.google.com/patent/US8749635B2/en
- https://patents.google.com/patent/US9635285B2/en
- https://patents.google.com/patent/US10694101B2/en
- https://patents.google.com/patent/US9990730B2/en
- https://patents.google.com/patent/US10366496B2/en
- https://patents.google.com/patent/US10726559B2/en
- https://patents.google.com/patent/US10152811B2/en
- https://www.flir.com/instruments/multi-spectral-dynamic-imaging/ (MSX 소개. 특허 번호는 없음)
- https://www.flir.com/patents (404, 확인 못 함)

## 6. 채택안과 구현 (2026-11-26)
권고 (d)와 (a)를 구현했다. 설정 > 화면 표시 방식에 두 모드가 추가됐다.
- **등온선**: 부드럽게 확대한 열화상 위에, 원시 카운트에서 마칭 스퀘어로 구한 같은 온도 선(둥근 온도 1·2·5·10도 간격, 최대 약 8줄)을 팔레트 색으로 그린다(`Contours`, 단위 테스트 6개). 선은 센서 값이 그 온도를 지나는 자리에 정확히 놓이며 가시광을 전혀 쓰지 않는다.
- **사진 + 등온선**: 같은 선을 가시광 사진(합성과 같은 정렬·시차 설정) 위에 그린다. 사진은 그리기만 하고 읽지 않는다(윤곽·고주파 추출 없음, IR 영상의 휘도도 수정하지 않음).
- **표시 전용**: 모든 측정값은 원시 픽셀에서 읽는다. 선을 그리는 코드는 가시광 비트맵을 입력으로 받지 않는다(`Contours.segments`는 카운트 배열만 받음).
- **기존 윤곽선 모드(`EDGES`)**: 기본 꺼짐이고 **릴리스 빌드에서는 목록에서 숨기며**(저장된 설정이 EDGES여도 부드럽게로 바뀜) 디버그 빌드에서만 고를 수 있다(개인·실험용). 청구항 요소와의 겹침(§3) 때문에 배포 대상에서 뺀다.
- **알파 혼합(`Blend`)**: 그대로 둔다. US 8,749,635(사용자 제어값으로 두 영상의 휘도부를 추출·스케일·병합)와의 관계는 §4(b)처럼 불명이라 변리사 확인 대상이다.

## 7. 이 구현이 피하는 것과 못 피하는 것
- 피한다(조사한 독립 청구항 기준): "가시광 영상에서 윤곽/고주파를 추출해 IR 영상에 결합"하는 요소가 없다 — 8,520,970 계열(D·F), 8,565,547·9,171,361, 9,471,970(C·D), 10,249,032(윤곽 요소), 11,514,563·12,518,348, EP 2 381 417, Fluke 9,990,730·10,366,496·10,726,559·10,152,811 전부.
- 못 피할 수 있는 것(확인 못 함): 등온선·"열 데이터 기반 윤곽 표시" 자체를 다루는 다른 특허(이번에 조사하지 않음), 선을 그린 위치의 색 표시에 관한 청구항, 한국·중국 대응 특허의 청구항. 이 문서는 법률 자문이 아니다.
