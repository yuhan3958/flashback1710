# Flashback 1710 코드 읽기

[English](ARCHITECTURE.md) · **한국어**

**처음에는 블록 하나를 놓고 녹화를 끝낸 뒤 그 순간으로 돌아가는 과정을 따라가 보자.** 녹화 파일에는 시작할 때 보이던 월드와 그 뒤에 받은 패킷, 직접 한 행동 일부가 들어 있다. 재생할 때는 별도의 월드를 만들고 그곳에 패킷을 적용한다. 그래서 같은 장면을 다른 카메라 위치에서 볼 수 있다.

[첫 실행](#첫-실행) · [녹화](#녹화) · [파일 열기](#파일-열기) · [재생 한 틱](#재생-한-틱) · [탐색](#탐색) · [역재생](#역재생) · [편집과 렌더링](#편집과-렌더링) · [종료](#종료) · [수정 지점과 테스트](#수정-지점과-테스트)

```mermaid
flowchart TD
    A["녹화 시작"] --> B["SnapshotCapture · 시작 월드"]
    B --> E["ReplayWriter · .fbr"]
    C["MixinNetworkManager · 패킷"] --> D["ReplayRecorder"]
    D --> E
    F["클라이언트 틱 · 체크포인트"] --> D
    E --> G["ReplayReader · 검증과 읽기"]
    G --> H["ReplayPlayer · 재생 제어"]
    H --> I["ReplayPlayback · 시간에 맞춰 패킷 적용"]
    I --> J["ReplaySession · ReplayWorld 관리"]
    J --> K["화면과 소리"]
    L["편집 화면"] --> H
    L --> M["ReplayEditorController · 키프레임 변경"]
    M --> N["ReplayEditorState"]
    N <--> O["ReplayEditStore · .fbr.fbe"]
    N --> H
```

## 첫 실행

저장소 루트의 Gradle Wrapper를 쓴다. [프로젝트 JDK 설정](../.java-version)은 25이며 [Kotlin 컴파일 대상](../build.gradle.kts)은 JVM 1.8이다. IntelliJ에서는 Gradle JVM과 게임 바이트코드 버전을 구분한다.

```powershell
.\gradlew.bat test
.\gradlew.bat runClient
```

macOS와 Linux에서는 `./gradlew test`, `./gradlew runClient`를 쓴다. 처음 실행하면 의존성과 게임 개발 환경을 준비하는 시간이 필요하다. 테스트 보고서는 `build/reports/tests/test/index.html`에 생긴다.

1. 월드에서 F9 또는 `/flashback record`로 시작한다. 시선을 돌리고, 손에 든 슬롯을 바꾸고, 블록을 놓는다.
2. F9 또는 `/flashback stop`으로 끝낸다. 인스턴스의 `replays/` 아래에 생긴 `.fbr`이 원본이다.
3. 메인 메뉴의 **Replays** 또는 `/flashback library`에서 파일을 연다. 처음에는 재생이 멈춰 있다. 타임라인의 빈 곳을 눌러 블록을 놓기 전후를 비교한다.
4. **Camera** 트랙에서 키를 하나 추가하고 종료한 뒤 같은 파일을 다시 연다. 같은 디렉터리의 `.fbr.fbe`에서 키가 복원되는지 본다.

### 소스의 시작점

[Java 소스](../src/main/java/me/yuhan8954/flashback)와 [Kotlin 소스](../src/main/kotlin/me/yuhan8954/flashback)는 같은 패키지 `me.yuhan8954.flashback`을 쓴다. IntelliJ에서 클래스 이름으로 검색하면 두 언어를 한 번에 찾을 수 있다. 처음 읽을 때는 아래 세 파일을 순서대로 열면 된다.

| 파일 | 먼저 볼 곳 | 확인할 내용 |
| --- | --- | --- |
| [Flashback1710.java](../src/main/java/me/yuhan8954/flashback/Flashback1710.java) | `preInit`, `init` | Forge가 호출한다. 설정을 읽고 이벤트, 명령, 키 바인딩을 등록한다. |
| [FlashbackRuntime.kt](../src/main/kotlin/me/yuhan8954/flashback/FlashbackRuntime.kt) | `onClientTick` | 게임이 반복해서 호출하는 시작 단계와 끝 단계에서 누가 일하는지 확인한다. |
| [ReplayPlayer.kt](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPlayer.kt) | `play`, `beginTick`, `tick`, `seek`, `stop` | UI와 명령이 공유하는 재생 제어 경로다. 녹화부터 보려면 [ReplayRecorder](../src/main/kotlin/me/yuhan8954/flashback/recording/ReplayRecorder.kt)로 간다. |

**틱**은 게임이 상태를 갱신하는 한 단계다. 리플레이에서는 1틱을 50ms로 계산한다. **패킷**은 서버와 클라이언트가 주고받는 메시지다. **Mixin**은 Minecraft 메서드가 실행되는 특정 지점에 모드 코드를 연결한다. 이벤트 구독만 따라가면 패킷 수집과 렌더링이 보이지 않으므로 [Mixin 등록 목록](../src/main/resources/mixins.flashback1710.json)도 확인한다.

### 패키지 지도

| 패키지 | 여기서 답을 찾을 질문 |
| --- | --- |
| `command`, `config` | 명령어 인수와 자동 녹화 설정은 어디서 읽을까? |
| `mixin` (Java) | 게임의 네트워크, 렌더링, 엔티티 변경을 어디서 가로챌까? |
| `recording` | 언제 녹화를 시작하고 어떤 패킷과 체크포인트를 남길까? |
| `snapshot` | 월드 상태를 어떻게 복사하고, 차이를 계산하고, 다시 만들까? |
| `io` | 파일에 어떤 순서로 쓰고 어디까지 읽을 수 있을까? |
| `replay` | 지금 몇 초이고 어느 패킷까지 적용했으며 어떤 월드를 보여 줄까? |
| `camera`, `replay/visual` | 시점, 이동 입력, HUD와 표시 시각은 어디서 제어할까? |
| `editor`, `editor/track` | 선택한 키는 무엇이고 두 키 사이의 값은 얼마일까? |
| `ui` | 버튼, 패널, 타임라인의 입력과 화면 좌표를 어떻게 처리할까? |

비슷한 이름이 헷갈리면 **상태가 언제 사라지는지**를 기준으로 읽는다. 녹화를 끝내면 `ReplayRecorder`의 파일별 상태가 사라진다. 탐색으로 월드가 교체되면 그 월드의 변경 기록도 교체되지만 `ReplaySession`과 편집 프로젝트는 유지된다. 재생을 끝내면 세션이 닫히고 다음에 열 때는 디스크에 저장한 두 파일에서 다시 시작한다.

## 녹화

### 시작 시점의 월드

[CommandFlashback](../src/main/kotlin/me/yuhan8954/flashback/command/CommandFlashback.kt), F9, [일시 정지 메뉴](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayPauseMenu.kt)가 모두 `ReplayRecorder`로 들어온다. [ReplayConfig](../src/main/kotlin/me/yuhan8954/flashback/config/ReplayConfig.kt)에서 자동 녹화를 켜면 접속 이벤트가 시작 요청을 남긴다. `FlashbackRuntime.startPendingRecording`은 월드와 플레이어가 모두 존재하는 틱까지 기다린다. 기본값은 접속 시 녹화 끔, 접속 종료 시 자동 저장 켬이다.

`startNew`는 [ReplayLibrary](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayLibrary.kt)에서 중복되지 않는 파일명을 얻는다. `start`는 기존 녹화를 닫고 [SnapshotCapture](../src/main/kotlin/me/yuhan8954/flashback/snapshot/SnapshotCapture.kt)로 월드 시간, 날씨, 플레이어, 로드된 청크, 타일 엔티티와 엔티티를 담는다. 청크는 월드의 구역이고 타일 엔티티는 상자처럼 블록에 붙은 추가 상태다. 이렇게 한 시점의 상태를 묶은 것이 **스냅샷**이다.

[ReplayWriter](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayWriter.kt)가 최초 스냅샷을 큐에 넣은 다음 녹화 시계를 시작한다. 전용 스레드가 헤더와 스냅샷을 쓰고 델타 계산과 프레임 인코딩을 담당한다. 종료 시 큐를 비운다. 파일 생성 날짜는 절대 시각인 밀리초로, 패킷과 체크포인트는 시작 이후 경과한 나노초로 저장한다.

### 그 뒤에 바뀌는 것

[MixinNetworkManager](../src/main/java/me/yuhan8954/flashback/mixin/MixinNetworkManager.java)가 수신과 송신을 가른다.

| 방향 | 녹화할 때 | 재생할 때 |
| --- | --- | --- |
| `CLIENTBOUND` 서버 → 클라이언트 | `processReceivedPackets`와 `channelRead0`의 우선 처리 경로에서 패킷 처리 전후에 `beginDispatch`와 `endDispatch` 호출 | `ReplaySession.processClientboundPacket`이 재생 전용 핸들러로 전달 |
| `SERVERBOUND` 클라이언트 → 서버 | `recordOutbound`가 이동·회전, 슬롯 변경, 팔 휘두르기, 일부 캐릭터 동작을 담는 네 종류의 패킷만 통과시킴 | `ReplayPacketProcessor.applyPlayerAction`이 녹화 속 캐릭터에 직접 반영 |

[ReplayPacketCodec](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCodec.kt)은 패킷 본문을 바이트로 변환한다. 모드 메시지인 `FMLProxyPacket`은 채널 이름도 필요하다. 원래 핸들러가 같은 버퍼를 계속 읽으므로 읽기 위치를 옮기지 않고 복사한다. [RecordedPacket](../src/main/kotlin/me/yuhan8954/flashback/replay/RecordedPacket.kt)은 이 바이트에 클래스명, 방향, 시각, 채널을 붙인 값이다.

### 중간 저장 지점

긴 녹화를 매번 처음부터 재생하면 탐색이 느리다. 그래서 `ReplayRecorder.tick`은 [CheckpointSchedule](../src/main/kotlin/me/yuhan8954/flashback/recording/CheckpointSchedule.kt)에 저장할 때가 됐는지 묻는다.

- **Delta**는 기본 30초마다 직전 스냅샷에 비해 바뀐 것과 사라진 것을 기록한다. [SnapshotDelta.create / apply](../src/main/java/me/yuhan8954/flashback/snapshot/SnapshotDelta.java)가 한 쌍이다.
- **Full**은 기본 300초마다 독립적으로 복원할 수 있는 전체 상태를 쓴다. 두 주기가 겹치면 Full 하나만 쓴다. 각 주기를 0으로 설정하면 해당 종류가 꺼진다.
- `packetIndex`는 캡처 시점까지 적용한 패킷 개수이며, 복원 후 **다음에 읽을 패킷의 0부터 시작하는 인덱스**이기도 하다. 네트워크 콜백과 클라이언트 틱이 같은 잠금을 사용하는 이유다.

`stop`이 writer를 닫으면 정상 종료 레코드가 붙는다. 파일 구조와 각 필드 크기는 [FORMAT.md](FORMAT.md)에 있다.

## 파일 열기

[ReplayLibraryController](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayLibraryController.kt)는 목록을 만들 때 파일마다 [ReplayReader](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayReader.kt)를 실행한다. 재생을 선택하면 `ReplayPlayer.play`가 선택한 파일을 다시 읽는다. 목록 표시부터 느리다면 이 두 단계의 시간을 따로 측정한다.

- v6과 v7은 이전 형식이다. 현재 v8은 레코드별 길이와 CRC32를 확인한다. 정상 종료는 `CLEAN`, 이전 형식은 `LEGACY`다.
- 최초 스냅샷까지 읽은 뒤 파일이 끊기면 `TRUNCATED`, 잘못된 레코드를 만나면 `CORRUPT`다. 그 앞까지 검증된 내용으로 재생을 시도할 수 있다. 헤더나 최초 스냅샷부터 읽지 못하면 목록에 표시하되 재생을 막는다.
- 길이는 마지막 패킷 시각과 마지막 체크포인트 시각 중 큰 값이다. 정지 버튼을 누른 시각을 따로 저장하지 않는다.

`play`는 이전 재생을 정리하고 구간 인덱스와 편집 상태를 준비한다. [ReplaySession.open](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplaySession.kt)이 기존 월드, 플레이어, 시점, 컨트롤러를 보관한 뒤 새 월드를 연결한다. [SnapshotRestorer](../src/main/kotlin/me/yuhan8954/flashback/snapshot/SnapshotRestorer.kt)는 월드 기본 상태 → 청크 → 타일 엔티티 → 엔티티 → 플레이어 순으로 복구한다. 이때 세 객체의 역할을 구분하면 카메라 관련 코드를 읽기 쉽다.

| 객체 | 하는 일 |
| --- | --- |
| `session.recordedPlayer` | 녹화 속 캐릭터다. 인벤토리와 이동을 재현한다. |
| `session.player` | 관전자다. 평소 `Minecraft.thePlayer`이며 소리를 듣는 위치를 시점에 맞춘다. |
| `Minecraft.renderViewEntity` | 실제로 화면을 보는 시점이다. 자유 카메라 또는 녹화된 캐릭터를 가리킨다. |

바닐라 패킷 핸들러는 `thePlayer`를 직접 읽는다. 따라서 수신 패킷을 처리하는 동안만 녹화 속 캐릭터로 바꾸고 `finally`에서 관전자를 복구한다. [ReplayNetworkManager](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayNetworkManager.kt)는 외부 송신을 무시하며 [ReplayNetHandler](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayNetHandler.kt)는 시간 보정과 리스폰 등을 재생에 맞춰 처리한다.

## 재생 한 틱

`playing`은 세션이 열려 있다는 뜻이다. **일시 정지 상태에서도 `playing`과 `paused`가 모두 참일 수 있다.** 그래야 멈춘 장면에서도 카메라와 편집기를 쓸 수 있다.

| 단계 | 실행 순서 |
| --- | --- |
| START | `ReplayPlayer.beginTick` → [ReplayClock.update](../src/main/java/me/yuhan8954/flashback/replay/ReplayClock.java) → In/Out 범위 보정 → [ReplayPlayback.advance](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPlayback.kt) → 월드 시각과 카메라 갱신 → 경계에서 정지 |
| 게임 갱신 | [ReplayWorld](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayWorld.kt)가 누적 재생 시각을 50ms로 나눈 값에서 지난번까지 완료한 틱을 뺀다. 그 횟수만큼 월드와 엔티티를 갱신한다. |
| END | 자동 녹화 요청 확인 → `ReplayPlayer.tick`에서 시각 효과, 카메라, 소리와 역재생 프레임 갱신 → 녹화 체크포인트 확인 → HUD와 편집 화면 동기화 |

실효 배속은 수동 배속 × Speed 트랙 값이다. 예를 들어 수동 2배에 트랙 0.25배면 실제 시간 100ms 동안 녹화 시각은 50ms 진행한다. 트랙이 비어 있으면 1배, 값이 0이면 시각이 멈춘다.

정방향에서는 [ReplayPacketCursor.processThrough](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCursor.kt)가 목표 시각 **이하**의 패킷을 파일 순서로 꺼낸다. [ReplayPacketProcessor](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPacketProcessor.kt)는 개별 패킷을 해석하고 적용한 뒤 되돌리기에 필요한 변경을 기록한다.

## 탐색

**예를 들어 12초에서 65초로 이동해 보자.** 30초와 60초에 델타가 있고, 60초의 `packetIndex`가 420이라고 가정한다.

1. 타임라인 빈 곳 클릭 → `ReplayTimelineWidget.seekToMouse` → `ReplayPlayer.seek` → `ReplayPlayback.seek`로 들어온다. 시간은 파일 전체 길이 안으로 제한한다. In/Out은 다음 `beginTick`에서 적용한다.
2. [ReplaySegmentIndex](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplaySegment.kt)는 이진 탐색으로 60초 구간을 고른다. 캐시에 없으면 시작 스냅샷에 30초, 60초 델타를 차례로 적용한다. 패킷과 체크포인트는 필요할 때 파일에서 읽는다.
3. `restoreSegment`가 `session.reset`으로 60초 월드를 새로 만든다. 마지막 Full 또는 시작점부터 420번 직전까지의 수신 FML 패킷만 다시 적용해 모드 상태를 보충한다. 이 작업을 코드에서는 `bootstrap`이라 부른다.
4. 커서를 420으로 맞춘다. `forward`가 420번부터 65초까지 처리하고 시계와 월드를 65초에 맞춘다. 65초에 패킷이 없어도 시각은 정확히 65초다.
5. 이전 역재생 프레임을 비우고 새 위치에서 한 장을 저장한다. 카메라와 시간대 효과도 갱신한다.

이미 62초에 있었다면 같은 구간에서 앞으로 이동하므로 월드를 유지한다. 68초에서 65초로 직접 탐색하면 뒤로 이동하므로 60초 상태부터 복원한다. 이 동작은 음수 배속을 선택한 경우와 다르다.

## 역재생

패킷에는 대개 변경 **후**의 값만 들어 있다. 예를 들어 상자 슬롯 내용이 바뀌었다는 패킷만으로는 이전 아이템을 알 수 없다. 이 때문에 최근 30초 동안 서로 다른 두 가지 기록을 메모리에 둔다.

| 기록 | 보관하는 것 | 복원 방식 |
| --- | --- | --- |
| [ReplayMutationJournal](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayMutationJournal.kt) | 블록, 청크, 인벤토리, 날씨, 엔티티의 이전 상태 등 | [ReplayMutationTimeline](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayMutationTimeline.kt)이 목표보다 늦은 변경부터 역순으로 꺼내 취소한다. |
| [ReplayReverseHistory](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayReverseHistory.kt) | [프레임](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayReverseFrame.kt)마다 위치, 방향, 속도와 패킷 인덱스 | 앞쪽 프레임까지 되돌려 움직임, 시계 기준, 날씨와 커서를 복원한 뒤 목표 시각까지 진행한다. |

엔티티를 저장하는 Minecraft 데이터 형식을 NBT라고 한다. [ReplayMutationState](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayMutationState.kt)는 NBT를 비교할 때 위치, 회전, 속도를 제외한다. 걷기만 해도 매번 큰 상태를 저장하는 일을 피하고, 움직임은 프레임에 맡긴다.

[ReplayReversePlanner](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayReverseCoverage.kt)는 두 기록이 **모두** 선택한 프레임을 포함하면 `IN_PLACE`를 고른다. 하나라도 부족하면 `REBUILD`를 고른다. 예를 들어 80초로 되감는데 이력이 부족하면 50초부터 80초까지 다시 진행하며 프레임을 만든다. 다음에 79.95초를 요청할 때도 쓸 수 있다. 복원 자체가 새 변경으로 기록되지 않도록 `withoutRecording`은 현재 월드의 저널에 적용한다.

## 편집과 렌더링

- **입력** — [ReplayTimelineWidget](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayTimelineWidget.kt)이 처음 누른 위치로 키 이동과 탐색을 구분한다. [ReplayTimelineViewport](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayTimelineViewport.kt)가 픽셀과 나노초 변환, 확대, 이동, 재생 헤드 추적을 맡는다.
- **변경** — [ReplayEditorController](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayEditorController.kt)가 명령을 받고 [ReplayEditorState](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayEditorState.kt)가 선택과 범위, 마커, 프로젝트를 관리한다. [ReplayEditProject](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayEditProject.kt)의 다섯 트랙과 마커 행을 구분한다.
- **평가** — [ReplayTrack](../src/main/java/me/yuhan8954/flashback/editor/track/ReplayTrack.java)은 같은 시각의 키를 교체하고 시각순으로 유지한다. 두 키 사이의 값은 [트랙 타입](../src/main/kotlin/me/yuhan8954/flashback/editor/track/type)이 계산한다. 자유 카메라는 [ReplayCameraEvaluator](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayCameraEvaluator.kt)에서 Orbit 값을 우선하고, 없으면 Camera 값을 쓴다.
- **저장** — 편집 명령이 성공하면 [ReplayEditStore](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayEditStore.kt)가 원본 옆의 임시 파일에 트랙, In/Out, 마커를 쓴 뒤 편집본을 교체한다. v1 카메라 편집도 읽는다. v2는 트랙마다 ID와 바이트 길이가 있어 모르는 트랙을 건너뛸 수 있다. 파일을 옮길 때는 원본과 편집본을 함께 옮긴다.
- **표시** — [ReplayMainPanel](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayMainPanel.kt)이 패널 크기를 정한다. [MixinEntityRenderer](../src/main/java/me/yuhan8954/flashback/mixin/MixinEntityRenderer.java)는 편집 패널을 먼저 그리고 남은 영역에 월드와 HUD를 그린다. FOV는 렌더링 때 읽고 Time of Day는 월드의 표시 시각만 덮는다. 패널과 화면 좌표는 [UI.md](UI.md)에 더 자세히 설명돼 있다.

## 종료

`ReplayPlayer.stop`은 시각 효과와 편집 화면을 닫고 `ReplaySession.close`를 호출한다. 카메라를 닫은 뒤 기존 월드와 플레이어가 있으면 원래 참조와 시점을 되돌리고, 메인 메뉴에서 시작했으면 메뉴로 돌아간다. 이후 재생 상태와 시계를 초기화한다. 탐색 중 `reset`에서는 이 복귀 정보를 덮어쓰지 않는다.

## 수정 지점과 테스트

[테스트 소스](../src/test/kotlin/me/yuhan8954/flashback)는 기능별로 나뉜다. 아래 테스트는 출발점이다. 실제 Mixin 호출 순서, 화면, 모드별 패킷 호환성은 개발 클라이언트에서도 확인한다.

| 바꾸려는 것 | 먼저 읽을 코드 | 관련 테스트 |
| --- | --- | --- |
| 녹화 주기 | `ReplayConfig`, `CheckpointSchedule` | [CheckpointScheduleTest](../src/test/kotlin/me/yuhan8954/flashback/recording/CheckpointScheduleTest.kt) |
| 새 패킷 지원 | `ReplayRecorder.recordOutbound`, `ReplayPacketCodec`, `ReplayPacketProcessor` | [ReplayPacketCodecTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCodecTest.kt) |
| 파일 형식, 손상 복구 | `ReplayWriter`, `ReplayReader`, `SnapshotReader` | [ReplayFormatV8Test](../src/test/kotlin/me/yuhan8954/flashback/io/ReplayFormatV8Test.kt) |
| 특정 시점에 블록이 사라짐 | `SnapshotDelta`, `ReplaySegmentIndex`, `ReplayPacketCursor` | [SnapshotDeltaTest](../src/test/kotlin/me/yuhan8954/flashback/snapshot/SnapshotDeltaTest.kt), [ReplayCheckpointResolverTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayCheckpointResolverTest.kt), [ReplayPacketCursorTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCursorTest.kt) |
| 배속, 역재생 | `ReplayClock`, `ReplayPlayback.reverseTo`, `ReplayMutationJournal` | [ReplayClockTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayClockTest.kt), [ReplayReverseScenarioTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayReverseScenarioTest.kt), [ReplayMutationStateTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayMutationStateTest.kt) |
| 새 편집 트랙 | `ReplayTrackType`, `ReplayEditProject`, `ReplayEditorTracks`, 컨트롤러, 인스펙터, [번역 파일](../src/main/resources/assets/flashback1710/lang) | [ReplayTrackTest](../src/test/kotlin/me/yuhan8954/flashback/editor/ReplayTrackTest.kt), [ReplayEditStoreTest](../src/test/kotlin/me/yuhan8954/flashback/io/ReplayEditStoreTest.kt) |
| 화면 크기, 확대, 드래그 | `ReplayEditorLayout`, `ReplayTimelineViewport`, `ReplayTimelineHitTest` | [ReplayMainPanelTest](../src/test/kotlin/me/yuhan8954/flashback/ui/ReplayMainPanelTest.kt), [ReplayTimelineViewportTest](../src/test/kotlin/me/yuhan8954/flashback/ui/ReplayTimelineViewportTest.kt) |

한 종류만 실행하려면 `./gradlew test --tests "*ReplayPacketCursorTest"`처럼 이름으로 필터링한다. 코드 변경 후에는 전체 테스트도 실행한다.

### 게임에서 확인할 순서

1. 70초 이상 녹화하면서 60초 전후에 서로 다른 블록을 놓는다. 기본 설정에서 체크포인트가 두 번 생길 시간을 둔다.
2. 처음부터 재생한 65초 화면과 12초 → 65초, 68초 → 65초로 이동한 화면을 비교한다. 블록, 선택 슬롯, 플레이어 위치를 확인한다.
3. 음수 배속으로 30초 이상 되감은 뒤 정방향으로 바꾼다. 같은 변화가 두 번 보이거나 빠지지 않는지 본다.
4. 자유 카메라에서 여러 번 탐색해 눈높이를 확인하고 Player 모드에서도 반복한다. 키를 저장하고 다시 열어 편집본을 확인한다.
5. 메인 메뉴와 월드 안에서 각각 재생을 시작하고 종료해 복귀 위치와 입력을 확인한다.

모드 고유 상태, 파티클, 소리의 역재생은 완전하지 않다. 재현할 때는 원본과 편집본, 모드 구성, 이동 전후의 시각, 일반 재생과 탐색 중 어느 쪽에서 달랐는지를 함께 남기면 원인을 좁히기 쉽다. 향후 검증 계획은 [GTNH 통합 계획](GTNH_INTEGRATION_PLAN.md)과 [로드맵](IMPLEMENTATION_ROADMAP.md)을 참고한다.
