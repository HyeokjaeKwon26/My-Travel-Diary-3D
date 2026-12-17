# My Travel Diary 3D

**한국어** · [English](README.en.md) · Android 8.0 이상 · **6.0.0**

휴대폰 사진이나 Google 지도 타임라인으로 여행 일기를 만드세요. 입체 지형 위에서 지나온 길을 다시 따라가고, 여러 여행에서 고른 사진을 한 권의 화보나 음악이 흐르는 영상으로 남길 수 있습니다.

**[Android APK 다운로드](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/download/v6.0.0/My-Travel-Diary-3D-6.0.0.apk)** · [6.0.0 변경 사항](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/releases/tag/v6.0.0) · [설치와 사용법](docs/INSTALLATION_3D.md) · [문제 신고](https://github.com/HyeokjaeKwon26/My-Travel-Diary-3D/issues)

<img src="docs/screenshots/6.0.0/playback.png" width="950" alt="그랜드 캐니언 예시 경로 재생" />

*6.0.0 렌더러로 그린 그랜드 캐니언 예시 경로입니다. 아래는 Android 에뮬레이터에서 배포용 앱을 실행해 촬영한 화면입니다.*

## 6.0.0에서 바닷가 여행 다시 보기

보스턴에서 공항으로 가는 길을 재생해 보세요. 지도를 확대하면 잘게 꺾이는 해안선과 항구가 보입니다. 기본 지도를 다른 테마로 바꿔도 같은 위치에 육지와 바다를 그립니다.

1. 기존 여행을 열고 **지도 설정 → 오프라인 지도**를 누르세요. 영상 제작 창에서도 같은 메뉴를 열 수 있습니다.
2. 용량을 확인하고 **지도 받기**를 누르세요. 휴대폰에서 경로를 계산해 필요한 [지도 구역](https://github.com/HyeokjaeKwon26/My-Travel-Diary-Maps/releases/tag/charts-v1.0.0)만 받습니다. Wi-Fi 자동 준비는 선택 사항입니다.
3. **준비 완료**가 뜨면 재생하세요. 저장한 해안선·호수·하천은 기본 지도와 다섯 테마, 내보낸 영상에 함께 쓰입니다. 여행을 다시 만들 필요가 없습니다.

<table>
<tr><th>받기 전 용량 확인</th><th>저장한 구역</th><th>오프라인 재생</th></tr>
<tr><td width="33%"><img src="docs/screenshots/6.0.0/coast.png" width="300" alt="받기 전 용량 확인" /></td><td width="33%"><img src="docs/screenshots/6.0.0/ready.png" width="300" alt="저장한 구역" /></td><td width="33%"><img src="docs/screenshots/6.0.0/coastalplaying.png" width="300" alt="오프라인 재생" /></td></tr>
</table>

**도로와 건물**은 지도 설정에서 **인터넷 상세 지도**를 켠 다음 재생을 멈추고 해당 구간을 둘러보세요. 여행을 재생하거나 영상을 만들 때는 기기에 있는 자료를 씁니다. 넓은 지역을 보거나 저장한 구역을 벗어나면 내장 지도가 나타납니다.

[5.5.0과 비교한 테스트 결과](docs/VERIFICATION_6_0.md)

## 사진으로 시작하는 여행 일기

**새 여행**에서 사진 또는 타임라인을 선택하세요. 사진만 가져오면 촬영일로 묶고 GPS가 있는 지점을 이은 추정 경로를 만듭니다. 시차 정보가 없는 사진은 촬영지의 시간대를 적용할 수 있습니다. 화면 아래 예시 여행으로 먼저 체험해 보세요.

<table>
<tr><th>여행 서재</th><th>여행 만들기</th><th>여행 일기</th></tr>
<tr><td width="33%"><img src="docs/screenshots/6.0.0/home.png" width="300" alt="여행 서재" /></td><td width="33%"><img src="docs/screenshots/6.0.0/import.png" width="300" alt="여행 만들기" /></td><td width="33%"><img src="docs/screenshots/6.0.0/journal.png" width="300" alt="여행 일기" /></td></tr>
</table>

## 한 해의 여행 묶기

**나의 세계 지도 → 연도 → 연간 하이라이트**를 여세요. 여행이나 달이 바뀌는 곳에 새 장이 시작됩니다. 첫 네 장까지는 한 장의 포스터로도 만들 수 있습니다. 사진 순서를 바꿔 표지를 고르고, 가장자리가 어떻게 잘리는지 확인한 뒤 PNG로 저장하세요.

<table>
<tr><th>나의 세계 지도</th><th>사진과 장 순서</th><th>포스터 미리보기</th></tr>
<tr><td width="33%"><img src="docs/screenshots/6.0.0/globe.png" width="300" alt="나의 세계 지도" /></td><td width="33%"><img src="docs/screenshots/6.0.0/album.png" width="300" alt="사진과 장 순서" /></td><td width="33%"><img src="docs/screenshots/6.0.0/poster.png" width="300" alt="포스터 미리보기" /></td></tr>
</table>

**여행 회고 쓰기**는 기기에서 분석한 사진 주제와 여행 기록을 참고해 초안을 만듭니다. 사진 중심과 월별 기록을 오가며 글을 고치고 저장하세요. 분류 결과는 틀릴 수 있습니다. 글을 만들기 위해 사진을 외부 AI 서비스에 보내지 않습니다.

<table>
<tr><th>연간 여행 통계</th><th>사진 중심 회고</th><th>월별 기록</th></tr>
<tr><td width="33%"><img src="docs/screenshots/6.0.0/year.png" width="300" alt="연간 여행 통계" /></td><td width="33%"><img src="docs/screenshots/6.0.0/memoir.png" width="300" alt="사진 중심 회고" /></td><td width="33%"><img src="docs/screenshots/6.0.0/months.png" width="300" alt="월별 기록" /></td></tr>
</table>

## 기존 여행에서 빠진 사진 찾기

여행 일기의 **사진 다시 고르기**에서 세 가지 방법을 고를 수 있습니다. 서재의 **작업**에서는 일반 재분석과 전체 재구성을 실행할 수 있습니다.

| 원하는 작업 | 선택 |
| --- | --- |
| 지금 기기에 있는 모델로 다시 고르기 | 빠른 재추천 |
| 등록된 사진의 품질과 명소를 다시 분석해 영상 길이별 추천 바꾸기 | 일반 재분석 |
| 허용한 갤러리에서 같은 기간의 사진을 찾고 배치 변경안 검토하기 | 전체 재구성 |

일반 재분석은 필요한 지역 모델을 내려받을 수 있습니다. 재구성은 선택한 변경만 적용합니다. 수동 대표 사진과 일기는 유지됩니다. 작업 뒤 상태가 그대로라면 직전 분석 결과를 한 번 되돌릴 수 있습니다.

<table>
<tr><th>작업 메뉴</th><th>사진 다시 고르기</th><th>백업과 복원</th></tr>
<tr><td width="33%"><img src="docs/screenshots/6.0.0/tasks.png" width="300" alt="작업 메뉴" /></td><td width="33%"><img src="docs/screenshots/6.0.0/modes.png" width="300" alt="사진 다시 고르기" /></td><td width="33%"><img src="docs/screenshots/6.0.0/backup.png" width="300" alt="백업과 복원" /></td></tr>
</table>

## 지도에서 영상까지

3D에서는 지형을 그리는 해상도가 달라져도 재생 화면의 크기는 유지됩니다. 영상 설정의 **지도 준비 상태**에서 구간마다 최대 다섯 지점의 상세 자료를 확인할 수 있습니다.

<table>
<tr><th>지도 설정</th><th>지도 테마</th><th>영상 만들기</th></tr>
<tr><td width="33%"><img src="docs/screenshots/6.0.0/settings.png" width="300" alt="지도 설정" /></td><td width="33%"><img src="docs/screenshots/6.0.0/themes.png" width="300" alt="지도 테마" /></td><td width="33%"><img src="docs/screenshots/6.0.0/export.png" width="300" alt="영상 만들기" /></td></tr>
</table>

**음악에 맞춰 사진 전환**을 켜면 기본 음악에서 소리가 강해지는 지점에 맞춰 사진 길이를 최대 0.18초 조정합니다. 동영상 클립과 직접 지정한 사진 길이는 유지합니다.

<table>
<tr><th>장면 편집</th><th>음악과 움직임</th><th>공개 전 위치 보호</th></tr>
<tr><td width="33%"><img src="docs/screenshots/6.0.0/editor.png" width="300" alt="장면 편집" /></td><td width="33%"><img src="docs/screenshots/6.0.0/motion.png" width="300" alt="음악과 움직임" /></td><td width="33%"><img src="docs/screenshots/6.0.0/public.png" width="300" alt="공개 전 위치 보호" /></td></tr>
</table>

**공개 전 위치 보호**는 출발지, 도착지, 집·직장과 직접 고른 장소 주변을 제외합니다. 반경은 500m, 1km, 2km 중에서 선택하세요. GPS가 불확실한 사진과 동영상은 빠집니다. 공개용 사진 화보와 영상에는 지도나 장소명이 들어가지 않습니다. 사진 속 얼굴과 간판은 직접 확인하세요.

## 백업과 저장 공간

**백업**에서 저장 시 검증한 날짜와 변경 여부를 확인하세요. 큰 여행은 전용 폴더에 분할 백업할 수 있습니다. 검증한 원본 조각은 다시 저장하지 않습니다. 복원할 때는 목록과 조각이 있는 폴더 전체가 필요합니다. 백업은 암호화되지 않으며 위치 정보와 원본 사진을 포함할 수 있습니다.

<table>
<tr><th>분할 백업</th><th>완성 영상과 저장 공간</th><th>앱 정보</th></tr>
<tr><td width="33%"><img src="docs/screenshots/6.0.0/folder.png" width="300" alt="분할 백업" /></td><td width="33%"><img src="docs/screenshots/6.0.0/storage.png" width="300" alt="완성 영상과 저장 공간" /></td><td width="33%"><img src="docs/screenshots/6.0.0/about.png" width="300" alt="앱 정보" /></td></tr>
</table>

[6.0.0 검증 범위와 결과](docs/VERIFICATION_6_0.md)

## 설치와 업데이트

**기존 3D 앱을 유지한 채 같은 종류의 APK를 설치하세요.** 먼저 사진 포함 ZIP 백업을 앱 밖에 저장하세요. JSON에는 사진과 동영상 원본이 들어 있지 않습니다. 초기 앱에서 옮기는 경우 [기존 앱 여행 이전 안내](docs/SIDE_BY_SIDE_MIGRATION.md)를 확인하세요.

**앱 실행 시 업데이트 확인**이 켜져 있으면 온라인에서 앱을 열 때 새 버전을 확인합니다. 알림이 보이지 않으면 서재 상단의 **ⓘ → 업데이트 확인**을 누르세요. **업데이트 다운로드 → 설치**를 누르고 Android에서 승인하면 됩니다.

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
