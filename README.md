# My Travel Diary 3D

**한국어** · [English](README.en.md) · Android 8.0 이상 · **12.0.1**

휴대폰 사진이나 Google 지도 타임라인으로 여행 일기를 만드세요. 입체 지형 위에서 지나온 길을 다시 따라가고, 여러 여행에서 고른 사진을 한 권의 화보나 음악이 흐르는 영상으로 남길 수 있습니다.

**[범용 APK 다운로드](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v12.0.1/My-Travel-Diary-3D-12.0.1-universal.apk)** · [ARM64용 APK](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v12.0.1/My-Travel-Diary-3D-12.0.1-arm64-v8a.apk) · [12.0.1 변경 사항](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/tag/v12.0.1) · [설치와 사용법](docs/INSTALLATION_3D.md) · [문제 신고](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)

기종을 모르면 범용 APK를 선택하세요. 이미 3D를 사용 중이라면 앱을 지우지 말고 설치 화면에서 **업데이트**를 누르세요.

**12.0.1** · 홈 화면에서 살구색 배경에 산과 강이 솟아오른 입체 지도로 3D 앱을 찾을 수 있습니다. [2D와 3D 아이콘 비교](docs/screenshots/12.0.1/launcher.png)

**12.0.0** · 기본 지도에서 산맥과 강, 도로를 따라가 보세요. 여정 재생과 영상 제작에서 자연 지형, 위성 지도, 위성 + 도로, 시네마를 각각 고를 수 있습니다. [지도 자료와 해상도](docs/earth-surface.md)

<img src="docs/screenshots/12.0.0/playback.png" width="950" alt="My Travel Diary 3D에서 그랜드 캐니언 예시 경로를 재생하는 화면" />

*Android 에뮬레이터에서 3D 12.0.0의 기본 지도로 그랜드 캐니언 예시 여행을 재생한 화면입니다. [보스턴·나이아가라 여행 일기](docs/screenshots/12.0.0/diary.png) · [검증 기록](docs/validation/12.0.0/README.md). 아래 사용 예시는 10.0.0 화면입니다.*

## 10.0.0에서 사진을 다시 고르는 법

일기의 **사진 다시 고르기**를 열면 기존 분석을 쓸 수 있는 사진과 명소만 더 확인할 사진이 몇 장인지 미리 볼 수 있습니다.

- **취향만 바꿨다면** ‘사진만 다시 고르기’를 누르세요. 저장된 분석이 충분하면 원본을 다시 열지 않고 여정과 영상 길이에 맞춰 추천을 바꿉니다.
- **명소 모델을 나중에 받았다면** ‘명소만 추가 확인’을 선택하세요. 대상 사진의 얼굴과 장면 분석은 그대로 씁니다. 촬영 위치와 장면을 함께 참고한 명소에는 추정이라고 표시합니다.
- **영상으로 남기려면** 제작 화면에서 예상 용량과 원본 접근 상태를 확인하세요. 자주 쓰는 설정은 ‘내 스타일 저장’으로 기억해 둘 수 있습니다.

서재에서는 파일명이나 일기 속 단어로 사진을 찾을 수 있습니다. 백업할 때는 **미백업 · 변경 · 미검증 여행만 선택**으로 확인이 필요한 여행을 모으세요.

## 사진을 고르는 동안 일기 먼저 보기

사진이나 타임라인을 가져와 여행을 저장하면 바로 지도와 일기를 열 수 있습니다. 앱은 그동안 여정 재생과 영상 길이별로 어울리는 사진을 고릅니다. 처음에는 휴대폰에 설치된 명소 모델만 사용합니다.

인물이나 명소를 더 자세히 확인하려면 **작업 → 여행별 일반 재분석 · 전체 재구성**에서 여행을 고르고 **정밀 분석**을 켜세요. 간편 검사로 넘어간 사진도 다시 살펴봅니다. 기존 여행을 새로 만들 필요는 없습니다.

<table>
<tr><th>여행 서재</th><th>여행 일기</th><th>정밀 분석</th></tr>
<tr><td width="33%"><img src="docs/screenshots/10.0.0/home.png" width="300" alt="여행 서재" /></td><td width="33%"><img src="docs/screenshots/10.0.0/journal.png" width="300" alt="여행 일기" /></td><td width="33%"><img src="docs/screenshots/10.0.0/precision.png" width="300" alt="정밀 분석" /></td></tr>
</table>

같은 장소에서 연속으로 찍은 사진은 분석용 이미지까지 같을 때만 결과를 공유합니다. 표정이나 구도가 달라지면 따로 검사합니다. 중간에 멈췄다면 **작업 → 완료된 항목 유지하고 다시 시작**을 누르세요. 전체 여행을 분석하다 멈춘 경우에는 서재의 **이어하기**를 선택하세요.

[9.0.0과 비교한 분석 시간·사진 선정·명소 인식 결과](docs/VERIFICATION_10_0.md)

## 사진으로 시작하는 여행 일기

**새 여행**에서 사진 또는 타임라인을 선택하세요. 사진만 가져오면 촬영일로 묶고 GPS가 있는 지점을 이은 추정 경로를 만듭니다. 시차 정보가 없는 사진은 촬영지의 시간대를 적용할 수 있습니다. 화면 아래 예시 여행으로 먼저 체험해 보세요.

<table>
<tr><th>여행 만들기</th><th>사진 다시 고르기</th><th>작업 기록</th></tr>
<tr><td width="33%"><img src="docs/screenshots/10.0.0/import.png" width="300" alt="여행 만들기" /></td><td width="33%"><img src="docs/screenshots/10.0.0/modes.png" width="300" alt="사진 다시 고르기" /></td><td width="33%"><img src="docs/screenshots/10.0.0/tasks.png" width="300" alt="작업 기록" /></td></tr>
</table>

## 기존 여행에서 빠진 사진 찾기

여행 일기의 **사진 다시 고르기**에서 목적에 맞는 방법을 선택하세요. 서재의 **작업**에서는 일반 재분석과 전체 재구성을 실행할 수 있습니다.

| 원하는 작업 | 선택 |
| --- | --- |
| 저장된 분석과 현재 취향으로 추천만 바꾸기 | 사진만 다시 고르기 |
| 기존 얼굴·장면 분석을 유지하고 필요한 사진의 명소만 확인하기 | 명소만 추가 확인 |
| 모델을 새로 받지 않고 등록된 사진 분석하기 | 모델을 받지 않고 분석 |
| 등록된 사진의 유효한 결과를 재사용하고 새 사진과 수정한 사진을 분석해 추천 바꾸기 | 일반 재분석 |
| 간편 검사한 사진도 얼굴과 명소를 자세히 확인하기 | 정밀 분석 켜기 |
| 허용한 갤러리에서 같은 기간의 사진을 찾고 배치 변경안 검토하기 | 전체 재구성 |

일반 재분석과 정밀 분석은 대륙별 명소 모델을 받을 수 있습니다. 모델 하나에 약 23~51MB입니다. 재구성은 선택한 변경만 적용합니다. 수동 대표 사진과 일기는 유지됩니다. 작업 뒤 상태가 그대로라면 직전 분석 결과를 한 번 되돌릴 수 있습니다.

## 지도에서 영상까지

3D에서는 지형을 그리는 해상도가 달라져도 재생 화면의 크기는 유지됩니다. 영상 설정의 **지도 준비 상태**에서 구간마다 최대 다섯 지점의 상세 자료를 확인할 수 있습니다.

<table>
<tr><th>지도 설정</th><th>지도 테마</th><th>영상 만들기</th></tr>
<tr><td width="33%"><img src="docs/screenshots/10.0.0/settings.png" width="300" alt="지도 설정" /></td><td width="33%"><img src="docs/screenshots/10.0.0/themes.png" width="300" alt="지도 테마" /></td><td width="33%"><img src="docs/screenshots/10.0.0/export.png" width="300" alt="영상 만들기" /></td></tr>
</table>

**장면 편집 → 여행 검토**에서 금색 점을 눌러 확인할 장면으로 이동하세요. **추천 시간으로 미리보기**를 누르면 직접 정한 사진 길이는 유지한 채 나머지 사진의 전환을 확인할 수 있습니다. **사진책에도 반영**을 켜면 자동으로 구성한 날짜에만 하루 최대 3장을 저장합니다.

**음악에 맞춰 사진 전환**을 켜면 기본 음악에서 소리가 강해지는 지점에 맞춰 사진 길이를 최대 0.18초 조정합니다. 동영상 클립과 직접 지정한 사진 길이는 유지합니다.

<table>
<tr><th>장면 편집</th><th>여행 검토</th><th>공개 전 위치 보호</th></tr>
<tr><td width="33%"><img src="docs/screenshots/10.0.0/editor.png" width="300" alt="장면 편집" /></td><td width="33%"><img src="docs/screenshots/10.0.0/review.png" width="300" alt="여행 검토" /></td><td width="33%"><img src="docs/screenshots/10.0.0/public.png" width="300" alt="공개 전 위치 보호" /></td></tr>
</table>

**보호 구역 설정 · 위치 없는 사진 상영본**을 열어 공개할 사진을 검토하세요. **공개 전 위치 보호**는 출발지, 도착지, 집·직장과 직접 고른 장소 주변을 제외합니다. 반경은 500m, 1km, 2km 중에서 선택하세요. GPS가 불확실한 사진과 동영상은 빠집니다. 공개용 사진 화보와 영상에는 지도나 장소명이 들어가지 않습니다. 사진 속 얼굴과 간판은 직접 확인하세요.

## 지명과 도로를 오프라인에서도 보려면

기본 지도에서도 현재 지역과 주변 도시를 볼 수 있습니다. 기존 여행을 열면 바로 적용됩니다. 여행을 다시 분석할 필요가 없습니다.

1. 여행 일기에서 **지도 설정 → 오프라인 지도**를 여세요. 영상 제작 창에서도 같은 메뉴를 사용할 수 있습니다.
2. **지도 받기**를 누르면 여행에 필요한 [해안선·호수·하천](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/tag/charts-v1.0.0)을 저장합니다. **준비 완료** 표시는 이 자료에 해당합니다.
3. 도로와 건물까지 보려면 **경로 상세 지도 저장**을 누르세요. 안내를 읽고 **동의하고 상세 지도 받기**를 선택하면 방문지와 주요 이동 구간을 따로 저장합니다.

<table>
<tr><th>오프라인 지도</th><th>경로 상세 지도</th><th>오프라인 재생</th></tr>
<tr><td width="33%"><img src="docs/screenshots/10.0.0/coast.png" width="300" alt="오프라인 지도" /></td><td width="33%"><img src="docs/screenshots/10.0.0/pack.png" width="300" alt="경로 상세 지도" /></td><td width="33%"><img src="docs/screenshots/10.0.0/coastalplaying.png" width="300" alt="오프라인 재생" /></td></tr>
</table>

기본 지도와 다섯 테마는 재생과 영상 제작에 같은 지도 자료를 씁니다. 한 여행에 최대 96개 타일을 고르므로 긴 경로에는 상세 지도가 없는 곳도 있습니다. 앱 전체에 저장할 수 있는 경로 상세 지도는 128MiB입니다.

경로 상세 지도를 받을 때 [OpenFreeMap](https://openfreemap.org/)에 IP 주소와 타일 좌표가 전달됩니다. 좌표 조합으로 이동 경로를 추정할 수 있습니다. **인터넷 상세 지도**는 일시정지한 화면 주변을 불러오는 별도 설정입니다.

## 한 해의 여행 묶기

**나의 세계 지도 → 연도 → 연간 하이라이트**를 여세요. 여행이나 달이 바뀌는 곳에 새 장이 시작됩니다. 첫 네 장까지는 한 장의 포스터로도 만들 수 있습니다. 사진 순서를 바꿔 표지를 고르고, 가장자리가 어떻게 잘리는지 확인한 뒤 PNG로 저장하세요.

<table>
<tr><th>나의 세계 지도</th><th>사진과 장 순서</th><th>포스터 미리보기</th></tr>
<tr><td width="33%"><img src="docs/screenshots/10.0.0/globe.png" width="300" alt="나의 세계 지도" /></td><td width="33%"><img src="docs/screenshots/10.0.0/album.png" width="300" alt="사진과 장 순서" /></td><td width="33%"><img src="docs/screenshots/10.0.0/poster.png" width="300" alt="포스터 미리보기" /></td></tr>
</table>

**여행 회고 쓰기**는 기기에서 분석한 사진 주제와 여행 기록을 참고해 초안을 만듭니다. 사진 중심과 월별 기록을 오가며 글을 고치고 저장하세요. 분류 결과는 틀릴 수 있습니다. 글을 만들기 위해 사진을 외부 AI 서비스에 보내지 않습니다.

<table>
<tr><th>연간 여행 통계</th><th>사진 중심 회고</th><th>월별 기록</th></tr>
<tr><td width="33%"><img src="docs/screenshots/10.0.0/year.png" width="300" alt="연간 여행 통계" /></td><td width="33%"><img src="docs/screenshots/10.0.0/memoir.png" width="300" alt="사진 중심 회고" /></td><td width="33%"><img src="docs/screenshots/10.0.0/months.png" width="300" alt="월별 기록" /></td></tr>
</table>

## 백업과 저장 공간

**백업**에서 저장 시 검증한 날짜와 변경 여부를 확인하세요. 큰 여행은 전용 폴더에 분할 백업할 수 있습니다. 검증한 원본 조각은 다시 저장하지 않습니다. 복원할 때는 목록과 조각이 있는 폴더 전체가 필요합니다. 백업은 암호화되지 않으며 위치 정보와 원본 사진을 포함할 수 있습니다.

<table>
<tr><th>백업과 복원</th><th>분할 백업</th><th>완성 영상과 저장 공간</th></tr>
<tr><td width="33%"><img src="docs/screenshots/10.0.0/backup.png" width="300" alt="백업과 복원" /></td><td width="33%"><img src="docs/screenshots/10.0.0/folder.png" width="300" alt="분할 백업" /></td><td width="33%"><img src="docs/screenshots/10.0.0/storage.png" width="300" alt="완성 영상과 저장 공간" /></td></tr>
</table>

## 설치와 업데이트

**기존 3D 앱을 유지한 채 같은 종류의 APK를 설치하세요.** 먼저 사진 포함 ZIP 백업을 앱 밖에 저장하세요. JSON에는 사진과 동영상 원본이 들어 있지 않습니다. 초기 앱에서 옮기는 경우 [기존 앱 여행 이전 안내](docs/SIDE_BY_SIDE_MIGRATION.md)를 확인하세요.

**앱 실행 시 업데이트 확인**이 켜져 있으면 온라인에서 앱을 열 때 새 버전을 확인합니다. 알림이 보이지 않으면 서재 상단의 **업데이트 확인**을 누르세요. **업데이트 다운로드 → 설치**를 누르고 Android에서 승인하면 됩니다.

<img src="docs/screenshots/10.0.0/about.png" width="300" alt="앱 정보와 빌드 번호" />

## 만든이와 프로젝트

**Hyeokjae Kwon, M.D., Ph.D.**

[Website](https://hyeokjaekwon26.github.io/) · [GitHub](https://github.com/HyeokjaeKwon26)

[원래 My Travel Diary](https://github.com/HyeokjaeKwon26/My-Travel-Diary)에서 출발해, 입체 지형과 움직이는 캐릭터로 여행을 되돌아보는 **My Travel Diary 3D**로 이어지는 프로젝트입니다. 3D 버전은 별도 앱이라 기존 2D 앱과 함께 설치할 수 있습니다.

## Disclaimer · 사용 전 알아두세요

- **여행을 추억하기 위한 앱입니다.** 지도·고도·장소 이름·이동수단에는 오차가 있을 수 있습니다. 끊긴 경로의 연결과 캐릭터 움직임에는 추정·연출이 포함되므로 길 안내나 정확한 위치 증명 용도로 사용하지 마세요.
- **원본과 백업을 보관하세요.** 사진 선택 결과와 JSON 백업에는 미디어 파일이 없습니다. 선택적으로 만든 앱 내부 보관본은 여행·앱 삭제 시 함께 삭제됩니다. 사진 포함 ZIP 백업을 앱 밖에 보관하세요.
- **공유 전에 영상을 확인하세요.** 장소 이름을 일반화해도 경로, 지도 글자, 사진 속 개인정보까지 가려지지는 않습니다. 지도·지형 요청에는 통신과 데이터 사용이 발생할 수 있습니다.
- **기기에 따라 재생 속도와 영상 제작 시간이 달라집니다.** 보증 및 책임 제한 조건은 [AGPL-3.0 라이선스](LICENSE)의 15–17항을 따릅니다.

**[전체 Disclaimer · 한국어 / English](DISCLAIMER.md)** · **[개인정보 안내](docs/PRIVACY_3D.md)**

---

### 더 알아보기

**[설치·사용 안내](docs/INSTALLATION_3D.md)** · **[다운로드와 버전 소식](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases)** · **[문제·의견 보내기](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)**

지도에는 © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), Natural Earth, [GSHHG](https://www.soest.hawaii.edu/pwessel/gshhg/), [OpenFreeMap](https://openfreemap.org/), [GeoNames](https://www.geonames.org/export/) 자료를 사용합니다. [지형](docs/TERRAIN_PACKS.md) · [음악](docs/MUSIC_LICENSES.md) · [AGPL-3.0](LICENSE).

개발에 참여하거나 기술 정보를 찾는 분은 **[개발자 문서](docs/DEVELOPMENT.md)**를 참고해 주세요.

풍경 자료는 [MODIS 토지 피복, Beck 외의 기후 평년값, NOAA 고도 자료](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps#data-credits-and-limitations)를 사용합니다. 가공 방식과 라이선스는 [자료 출처](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/blob/main/LANDCOVER.md)에서 확인할 수 있습니다.

사진 속 명소는 여행 지역에 맞는 [Google Landmarks v1](https://www.kaggle.com/models/google/landmarks/tfLite) 모델로 분석합니다. [지명 자료와 모델 출처](app/src/main/assets/place_sources.txt)
