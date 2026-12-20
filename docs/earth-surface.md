# 12.0.0 빌드 97 지표 지도

기본 지도, 자연 지형, 위성 지도, 위성 + 도로, 시네마는 2D와 3D에서 같은 지리 자료를 읽습니다. 여정 재생과 동영상은 각각 선택한 지도를 사용합니다. 기존 `original` 설정은 기본 지도로 이어집니다. 다섯 일러스트 테마의 선택 값은 유지됩니다.

## 자료와 가공

- [NASA Earth Observatory, Blue Marble Next Generation with Topography](https://science.nasa.gov/earth/earth-observatory/blue-marble-next-generation/base-topography/)의 2004년 7월 [전 세계 합성 영상](https://assets.science.nasa.gov/content/dam/science/esd/eo/images/bmng/bmng-topography/july/world.topo.200407.3x21600x10800.jpg)입니다. 원본은 21,600 × 10,800픽셀입니다. 광역의 식생과 지형을 구분하는 자료로 사용합니다. 개별 건물이나 현재 모습을 보여 줄 해상도는 제공하지 않습니다. NASA의 [자료 사용 안내](https://science.nasa.gov/earth/faq/)를 참고하세요.
- [NOAA ETOPO 2022](https://www.ncei.noaa.gov/products/etopo-global-relief-model)에서 산출한 기존 `world.hshade`와 Rolf Simoes / OpenGeoHub의 MODIS MCD12Q1 기반 토지피복 자료 `world.bin`을 색상과 음영 계산에 사용했습니다. [토지피복 자료와 이를 가공한 지표 타일의 CC BY-SA 4.0 조건](https://creativecommons.org/licenses/by-sa/4.0/)을 적용합니다.
- `tools/BuildEarth.java`는 위경도를 Web Mercator로 변환하고 광역 타일 0~6단계를 만듭니다. 원본 색상 계열과 지형 음영 계열을 함께 저장합니다. 최대 가로 해상도는 16,384픽셀입니다. 해안선과 호수의 최종 모양은 벡터 자료로 결정합니다. 서버나 계정 없이 사용하며 지도 화면과 영상에 같은 변환을 적용합니다.
- 시가지와 도로, 하천은 [Natural Earth](cartography-sources.json)에서 가져왔습니다. 별도 동의 후 저장하는 도로·건물 등에는 © OpenStreetMap contributors, OpenMapTiles, OpenFreeMap 자료를 사용합니다. 경로를 따라 받는 벡터 타일은 최대 192개, 전송 및 복사한 타일 본문은 1회 최대 24MiB, 보관 한도는 128MiB입니다. 사진 등 사용자 여행 기록은 전송하지 않습니다. 요청한 타일 좌표로 방문 지역이 드러날 수 있습니다. 위성 지도와 자연 지형에서는 도로 타일 요청을 생략합니다.

## 재생성

JDK 17에서 위 원본을 `world.jpg`로 내려받고 저장소 루트에서 아래 명령을 실행합니다. 원본 해시는 생성기가 확인합니다.

```sh
java -Xmx2800m tools/BuildEarth.java world.jpg app/src/main/assets
```

빌드 97의 `app/src/main/assets/environment/earth.atlas` SHA-256은 `ec2dce685debfd1cf37783fb645993a08ff80dfed0776e35798787d8e8463a5e`입니다.
