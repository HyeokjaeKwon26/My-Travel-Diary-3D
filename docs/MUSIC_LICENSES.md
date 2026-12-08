# Traveler - 내장 음원 라이선스 및 저작권 명세 (Music Licenses & Redistribution Rights)

본 문서는 Traveler 애플리케이션에 내장된 오프라인 배경 음악(Soundtrack)의 저작권, 출처 및 재배포 라이선스 검증 내역을 기록합니다.

---

## 1. 정책 및 원칙 (Policy)

* **100% 오프라인 & Zero-Network**:
  * 모든 배경 음악은 APK 내 로컬 리소스(`app/src/main/res/raw/`)로 번들링되어 제공되며, 런타임 스트리밍, 외부 네트워크 요청, API 키, 계정 로그인을 일체 요구하지 않습니다.
  * 비행기 탑승 모드(Airplane Mode) 및 완전한 오프라인 상태에서도 동일하게 재생됩니다.
* 새 사진전 연주곡은 Gemini에서 이 프로젝트를 위해 생성했습니다. 기존 두 곡의 출처는 아래에 따로 기록합니다. 생성 음원에 CC0 라이선스를 적용하지 않습니다.

## 사진전 기본곡 · 창가의 여행 (The Window Seat)

- Gemini 앱의 음악 만들기 도구에서 표준 길이와 연주곡을 선택했습니다. 사진, 여행 기록, 개인 자료는 프롬프트에 포함하지 않았습니다.
- [생성 프롬프트](GEMINI_WINDOW_SEAT.txt) · [Gemini 음악 안내](https://support.google.com/gemini/answer/16901237)
- 원본에서 오디오만 추출하고 양끝 무음과 음량을 조정해 `gallery_window.m4a`에 저장했습니다. 길이는 약 143초입니다. 음악을 끄면 공유용 HTML에 음원을 넣지 않습니다.
- 공개 배포나 상업적 재사용 전에는 적용되는 서비스 약관과 이용 범위를 확인하세요.

---

## 2. 번들링 음원 상세 내역 (Bundled Tracks)

### Track 01: Travel Memories (기본 내장 트랙)
* **파일명**: `traveler_memories.wav` (또는 `traveler_memories.ogg`)
* **표시 트랙명**: `Travel Memories`
* **장르 / 스타일**: Calm, warm, nostalgic, light acoustic guitar & ambient piano arpeggio (Cmaj7 $\rightarrow$ Am9 $\rightarrow$ Fmaj7 $\rightarrow$ Gsus4)
* **길이 및 루프**: 24.0초 무봉제(Seamless) 루프
* **작곡 및 제작**: Traveler Project Original Synthesis (`tools/generate_soundtrack.py`)
* **라이선스 & 저작권 포기 선언 (CC0 1.0 Dedication)**:
  * 본 음원은 Traveler 프로젝트에 의해 직접 작곡 및 합성된 오리지널 음원으로서, **Creative Commons Zero v1.0 Universal (CC0 1.0)** 조건에 따라 전세계 저작권 및 인접권을 포기하고 퍼블릭 도메인(Public Domain)으로 기증되었습니다.
* **재배포 권한**: 영구적(Perpetual), 전세계적(Worldwide), 무제한 앱 내 번들링 및 재배포 허용.
* **마스터링**: 피크 진폭 정규화(Peak Normalization, -1.5dBFS) 완료.
* **출처 검증일**: 2026-08-24

---

### Track 02 · 빛이 머문 자리

사진전 자동 상영을 위해 만든 80초 길이의 피아노곡입니다. `tools/generate_gallery_music.py`에 24마디의 악보와 합성 과정이 들어 있습니다. 외부 녹음이나 샘플을 사용하지 않습니다.

- `gallery_light.m4a` · AAC 112 kb/s · 44.1 kHz 스테레오 · 72 BPM
- 사진전 설정에서 음악을 선택하면 HTML에 음원을 한 번만 넣습니다. 선택을 해제하면 음원을 넣지 않습니다.
- 상영 중 음표 버튼은 현재 재생에만 적용됩니다. 음악 없이 공유하려면 사진전 설정에서 배경음악을 해제한 뒤 다시 저장하세요.

## 3. 여정 재생 오디오 엔진 (Audio Architecture)

* **컴포넌트**: `com.traveler.feature.map.audio.TravelSoundtrackPlayer`
* **오디오 포커스**: `AudioAttributes.USAGE_MEDIA` 및 `AudioManager.OnAudioFocusChangeListener` 준수 (전화 수신/타 앱 실행 시 자동 일시정지 및 덕킹 지원).
* **속도 독립성**: 시각적 스토리 재생 속도(0.5×, 1×, 1.5×, 2×, 3×)가 변경되어도 음원의 피치와 템포는 1× 정속을 유지하여 왜곡 방지.
* **라이프사이클**: 여행 재생 활성화 시에만 재생되며, 일시정지/백그라운드/종료 시 자동으로 중단 및 리소스 회수.
