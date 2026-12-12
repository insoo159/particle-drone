# Particle Drone 指令說明

Fabric 1.21.11（Java 21）｜純伺服器端 mod｜用粒子做的無人機與燈光秀

> 進遊戲輸入 `/drone ` 再按 Tab，看得到 `launch`、`show`、`strobe`、`resolution` 就是最新版。
> 開關類指令要輸入 **`true` / `false`**（不是 on / off）。
> 指令方塊裡的指令不用加開頭的 `/`。

---

## 目錄

1. [單台無人機](#1-單台無人機)
2. [燈光秀（多台）](#2-燈光秀多台)
3. [指令方塊用法](#3-指令方塊用法)
4. [效能與限制](#4-效能與限制)
5. [安裝與編譯](#5-安裝與編譯)
6. [常見問題](#6-常見問題)

---

## 1. 單台無人機

### 起飛與移動

| 指令 | 說明 |
|---|---|
| `/drone launch` | 從你前方地面起飛，飛到前方 30 格、上方 45 格的天空 |
| `/drone launch <x y z>` | 起飛到指定天空座標，可用相對座標，例如 `/drone launch ~ ~60 ~` |
| `/drone goto <x y z>` | 已在空中時，飛到新位置 |
| `/drone spawn` | 直接在你身旁生成（跟隨模式，沒有起飛動畫） |
| `/drone follow` | 切換成跟隨你 |
| `/drone stay` | 原地懸停 |
| `/drone remove` | 收回無人機，並清除補光方塊 |

**起飛流程**：倒數 3、2、1 → 螺旋槳加速 → 火焰推進升空 → 水平飛到座標 → 提示音 → 畫面由上往下展開。

### 直接指定座標（不需要玩家）

```
/drone at <起飛點 x y z> <目標點 x y z> <yaw>
```

| 部分 | 說明 |
|---|---|
| 起飛點 | 無人機在地面暖機、起飛的位置 |
| 目標點 | 飛到天空後懸停的位置，畫面就顯示在這裡 |
| yaw | **螢幕正面朝向的方向**：`0` 朝南、`90` 朝西、`180` 朝北、`-90` 朝東。觀眾要站在這一側看 |

**範例**
```
/drone at 100 64 200 100 120 260 180
/drone write 歡迎光臨
```
→ 無人機從 (100, 64, 200) 起飛，飛到 (100, 120, 260) 懸停，螢幕朝北，文字是「歡迎光臨」。

- 這台是**全域無人機**：不屬於任何玩家，玩家離線不會消失，指令方塊、主控台、任何人都能控制。
- 之後的 `write`、`image`、`color`、`scale`、`resolution`、`light`、`strobe`、`yaw`、`goto`、`stay`、`clear`、`remove` 都可以由指令方塊執行，會控制這台全域無人機（執行者自己有無人機時，控制的是自己的）。
- `follow` 對全域無人機無效（沒有主人可跟）。
- 再執行一次 `/drone at ...` 會取代上一台全域無人機，並保留畫面與外觀設定。
- 座標可用 `~`，也可搭配 `execute in minecraft:the_nether run ...` 指定維度。

### 寫字與圖片

| 指令 | 說明 |
|---|---|
| `/drone write <文字>` | 在螢幕上寫字，用 `\|` 換行，例如 `/drone write 你好\|歡迎光臨` |
| `/drone color <RRGGBB>` | 文字顏色（6 位 16 進位，不用加 #），下次 write 才生效 |
| `/drone image <檔名>` | 顯示 `config/particledrone/images/` 裡的圖片（png / jpg / gif） |
| `/drone image <網址>` | 顯示網路圖片（http / https） |
| `/drone clear` | 清除螢幕 |

### 外觀與效果

| 指令 | 說明 |
|---|---|
| `/drone resolution <24~128>` | 解析度，預設 80（圖片最長邊像素；文字字體＝解析度÷4）。設定後要重新 `write` / `image` 才生效 |
| `/drone scale <0.02~1.0>` | 像素間距（格），預設 0.16。解析度提高後畫面會變大，可把 scale 調小 |
| `/drone light <true/false>` | 夜間補光（隱形光源方塊），預設 true |
| `/drone strobe <true/false>` | 閃光燈：每 10~20 秒隨機雙閃一次，預設 true |
| `/drone yaw <度數>` | 固定螢幕朝向（0＝南、90＝西、180＝北、-90＝東） |
| `/drone yaw auto` | 螢幕自動面向你（預設） |

### 範例

```
/drone launch ~ ~60 ~
/drone write 大家好|歡迎來到伺服器
/drone color FFAA00
/drone resolution 100
/drone scale 0.12
/drone image logo.png
/drone strobe false
/drone remove
```

---

## 2. 燈光秀（多台）

很多台無人機一起表演，**每台是一顆發光的點**，在天空排成圖案並自動變換。台數 4 ~ 10000。

### 開始與結束

| 指令 | 說明 |
|---|---|
| `/drone show go <數量> [文字]` | **一個指令搞定**：排隊 + 倒數 + 起飛 + 自動表演（循環）。文字可省略 |
| `/drone show start <數量> [x y z]` | 只排隊起飛，圖案之後自己指定。不給座標＝飛到你前方高空 |
| `/drone show demo [文字]` | 自動表演：球體 → 愛心 → 星星 → 雙螺旋 → 波浪 → 圓環（→ 你的文字），每個隊形約 12 秒起，循環播放 |
| `/drone show stop` | 結束表演，無人機飛回降落 |

### 直接指定座標與朝向（不需要玩家）

```
/drone show at <起飛點 x y z> <表演中心 x y z> <yaw> <數量> [demo [文字]]
```

| 部分 | 說明 |
|---|---|
| 起飛點 | 無人機一開始排隊的地面位置（填方塊座標即可，會自動置中） |
| 表演中心 | 隊形的中心點，也就是天空中表演的位置 |
| yaw | **隊形正面朝向的方向**：`0` 朝南、`90` 朝西、`180` 朝北、`-90` 朝東。觀眾要站在這一側看 |
| 數量 | 4 ~ 10000 |
| `demo [文字]` | 加上去就會立刻自動表演；不加則只起飛，之後再用 `shape` / `text` / `image` 設定 |

**範例**
```
/drone show at 100 64 200 100 130 260 180 3000 demo 新年快樂
```
→ 起飛點在 (100, 64, 200)，在 (100, 130, 260) 的天空表演，正面朝北（觀眾站在北邊往南看），3000 台自動表演。

- 座標可以用 `~`（相對於指令執行位置），也可以搭配 `execute in minecraft:the_nether run ...` 指定維度。
- 這種表演是**全域**的：不屬於任何玩家，玩家離線也不會結束。
- 之後任何人（或指令方塊）輸入 `shape`、`text`、`image`、`size`、`stop`、`facing` 都能控制它（自己有另一場表演的玩家除外，會控制自己的那場）。
- 再執行一次 `show at` 會取代上一場全域表演。

### 換圖案

| 指令 | 說明 |
|---|---|
| `/drone show shape <名稱>` | 手動換隊形：`heart` `circle` `star` `sphere` `helix` `wave` |
| `/drone show text <文字>` | 排成文字（建議 150 台以上、文字 4 字以內） |
| `/drone show image <檔名或網址>` | 排成圖片，保留原本顏色 |

### 調整

| 指令 | 說明 |
|---|---|
| `/drone show size <3~60>` | 隊形半徑（格）。預設＝max(14, √台數) |
| `/drone show color <RRGGBB>` | 文字顏色（下次 text 生效） |
| `/drone show facing <yaw>` | 固定隊形正面朝向（同 `at` 的 yaw），變形時生效 |
| `/drone show facing auto` | 自動面向起點（預設） |
| `/drone show gap <0.4~6>` | 圖片模式：相鄰無人機的間距（格），預設 1.2，越小越緊密。下次 image 生效 |
| `/drone show led <0.5~4>` | 固定光點大小。圖片太稀疏時調大（例如 2） |

### 表演流程

倒數 3、2、1 → 地面一排綠燈閃爍 → 全部先後垂直升空（尾跡）→ 平移到位 → **每台到位時閃一下白光** → 換隊形時全部重新飛行。

### 圖片怎麼變清楚

- 會依你的台數，自動算出「剛好不超過台數」的最大解析度，**整張圖每個像素都用上**，排成整齊的點陣，顏色用區域平均。
- 約略解析度：1000 台 ≈ 32×32、5000 台 ≈ 70×70、10000 台 ≈ 100×100。
- 圖片不會被放大：來源太小，像素就不會變多。建議用 300 像素以上、主體清楚、背景透明或單色的圖。
- 台數多時，輪廓類隊形（愛心、星星、圓環）會自動做成由外到內的多層，看起來是填滿的。

**最清楚的設定範例**
```
/drone show start 8000
/drone show gap 1
/drone show led 1.6
/drone show image logo.png
```

---

## 3. 指令方塊用法

`/drone show ...` 全部可以放進指令方塊、主控台、function，**不需要玩家在線上**。

**固定座標、固定朝向（推薦，位置不會因為方塊擺放而改變）**
```
drone show at 100 64 200 100 130 260 180 5000 demo 新年快樂
```

**一個方塊開秀（脈衝模式，位置依指令方塊）**
```
drone show go 5000 新年快樂
```
停止用另一個方塊：`drone show stop`

**指定起點與方向**
```
execute positioned 100 64 200 rotated 90 0 run drone show go 5000 新年快樂
```

**一組按鈕範例（各用一個脈衝指令方塊）**
```
drone show start 1000
drone show shape heart
drone show text 你好
drone show image logo.png
drone show stop
```

**規則**
- **一定要用「脈衝」模式，不要用「循環」**，否則每 tick 都會重新開始表演。
- 起點位置＝指令方塊位置，方向＝方塊朝向；用 `execute` 可以改。
- 指令方塊、主控台、function、`show at` **共用同一場「全域」表演**；玩家自己用 `start` / `go` 開的則是每人各一場，玩家離線時結束。
- 玩家離線時，該玩家的表演會自動結束；指令方塊的表演不受影響。

**單台無人機用指令方塊（推薦：直接用座標，不需要玩家）**
```
drone at 100 64 200 100 120 260 180
drone write 歡迎光臨
drone image logo.png
drone remove
```

**單台無人機用指令方塊（綁定某位玩家）**：用 `execute as` 指定玩家
```
execute as @p run drone launch ~ ~60 ~
execute as @p run drone write 歡迎光臨
execute as @p run drone strobe false
```

---

## 4. 效能與限制

- **每台無人機只能當一個點**，所以台數決定畫面像素上限。
- 台數多時，每台不是每 tick 都更新，而是錯開輪流送：每位玩家每 tick 約最多 700 顆粒子（超過 6300 台時提高到 台數÷9）。5000 台 ≈ 每台每 8 tick 更新一次，光點會輕微閃爍。
- 5000 台時每位觀眾約每秒 14000 顆粒子，**建議先用 1000 台測試，再往上加**，並限制同時觀看的人數。
- 客戶端粒子上限約 16000，**超過約 8000 台可能有光點被丟掉**。
- 觀眾的粒子設定要是「全部」，設成「減少」或「最少」會看不到。
- 大型表演的夜間補光只放在人最多的 48 個區塊，晚上看起來會比較暗。
- 夜間補光用的是隱形光源方塊，收回、離線、關服時自動清除。若伺服器崩潰留下殘留，可用：
  `/fill ~-30 ~-30 ~-30 ~30 ~30 ~30 air replace minecraft:light`
- 請在**平地**開始燈光秀，無人機會排在前方地面（台數多時排成多層方陣）。
- 無人機不會在伺服器重啟後保留。
- 目前所有人都能輸入 `/drone`。公開伺服器建議搭配權限外掛，只開放給指令方塊或管理員。
- 中文字需要伺服器系統有 CJK 字型（Windows、macOS 通常有，Linux 可能要自己裝）。

---

## 5. 安裝與編譯

**專案檔案**（`src/main/java/tw/particledrone/`）

| 檔案 | 用途 |
|---|---|
| `ParticleDroneMod.java` | 進入點、單台指令、清理 |
| `Drone.java` | 單台無人機 |
| `Show.java` | 燈光秀主程式 |
| `ShowCommands.java` | `/drone show` 指令 |
| `Shapes.java` | 隊形（愛心、星星…） |
| `Bitmaps.java` | 文字、圖片轉點陣 |

貼檔案時，**每個檔案開頭的 `public class` 名稱要和檔名一致**。

**GitHub Actions 編譯**
1. 把整個專案（含隱藏資料夾 `.github`）上傳到 repo，Actions 會自動編譯。
2. 完成後在 Actions 該次執行最下面的 **Artifacts** 下載 jar。
3. 設定：Gradle 9.2.0、Loom 1.14.10、Java 21。

**安裝**
1. 安裝 Fabric（installer 選 1.21.11）與 **Fabric API**。
2. 把 `particle-drone-1.0.0.jar`（**不是** `-sources.jar`）放進 `mods` 資料夾。
3. 只需要裝在伺服器端；單人遊戲則裝在自己的客戶端。
4. `mods` 裡舊版 jar 要刪掉，只留一個。

---

## 6. 常見問題

| 問題 | 解法 |
|---|---|
| 沒有 `launch` / `show` 指令 | 用到舊 jar。確認 Actions 最新一次是綠色，從那次下載，並刪掉 `mods` 裡的舊檔 |
| Chrome 擋下載 jar | 在 `chrome://downloads` 點「保留危險檔案」，或改用其他瀏覽器 |
| 編譯出現 `duplicate class` | 某個 .java 檔貼成別的檔案內容，檢查每個檔案的 `public class` 名稱 |
| 編譯出現 `No matching variant of fabric-loom` | `build.gradle` 的 Loom 要 1.14.10，`build.yml` 的 Gradle 要 9.2.0 |
| 看不到粒子 | 粒子設定改「全部」；離太遠（超過約 200 格）也不會送 |
| 圖片載入失敗 | 檔案放 `config/particledrone/images/`；格式用 png / jpg / gif（不支援 webp） |
| 圖片太模糊 | 用更大的圖、增加台數、縮小 `show gap`、調大 `show led` |
| 指令方塊一直重新開始 | 方塊改成「脈衝」，不要用「循環」 |
