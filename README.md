# Particle Drone 指令說明（Fabric 1.21.11）

> 輸入 `/drone ` 再按 Tab，能看到的子指令就是你目前這個 jar 有的功能。
> 如果看不到 `launch`，代表你用的是舊版 jar。

## 1. 起飛與移動

| 指令 | 說明 |
|---|---|
| `/drone launch` | 從你前方地面起飛，飛到你前方 30 格、上方 45 格的天空 |
| `/drone launch <x y z>` | 起飛到指定天空座標，可用相對座標，例如 `/drone launch ~ ~60 ~` |
| `/drone goto <x y z>` | 已經在空中時，飛到新位置 |
| `/drone spawn` | 直接在你身旁生成（跟隨模式，沒有起飛動畫） |
| `/drone follow` | 切換成跟隨你 |
| `/drone stay` | 原地懸停 |
| `/drone remove` | 收回無人機，並清除補光方塊 |

起飛流程：倒數 3、2、1 → 螺旋槳加速 → 火焰推進升空 → 飛到座標 → 提示音 → 畫面由上往下展開。

## 2. 寫字與圖片

| 指令 | 說明 |
|---|---|
| `/drone write <文字>` | 在螢幕上寫字，用 `\|` 換行，例如 `/drone write 你好\|歡迎光臨` |
| `/drone color <RRGGBB>` | 設定文字顏色（6 位 16 進位，不用加 #），下次 write 才生效 |
| `/drone image <檔名>` | 顯示 `config/particledrone/images/` 裡的圖片（png / jpg / gif） |
| `/drone image <網址>` | 顯示網路圖片（http 或 https） |
| `/drone clear` | 清除螢幕 |

## 3. 外觀與效果

| 指令 | 說明 |
|---|---|
| `/drone scale <0.02~1.0>` | 像素間距，數字越大畫面越大（預設 0.2） |
| `/drone light <true/false>` | 夜間補光，預設 true |
| `/drone strobe <true/false>` | 閃光燈，每 10~20 秒隨機雙閃，預設 true |
| `/drone yaw <度數>` | 固定螢幕朝向（0 = 南、90 = 西、180 = 北、-90 = 東） |
| `/drone yaw auto` | 螢幕自動面向你（預設） |

> 開關類的指令要輸入 **`true` 或 `false`**，不是 on / off。
> 例如：`/drone strobe false`、`/drone light true`。

## 4. 快速範例

```
/drone launch ~ ~60 ~
/drone write 大家好|歡迎來到伺服器
/drone color FFAA00
/drone scale 0.3
/drone image logo.png
/drone strobe false
/drone remove
```

## 5. 注意事項

- 圖片最長邊會縮到 56 像素，約 3000 顆粒子，太大的圖會被縮小。
- 夜間補光會放隱形的光源方塊，收回、離線、關服時自動清除。若伺服器崩潰留下殘留，可用：
  `/fill ~-30 ~-30 ~-30 ~30 ~30 ~30 air replace minecraft:light`
- 玩家離線時無人機會消失，伺服器重啟後不會保留。
- 這個 mod 只需要裝在伺服器端（單人遊戲則裝在自己的客戶端）。

---

## 6. 無人機燈光秀（很多台一起表演）

每台無人機是一顆發光的點，一次起飛幾十到兩百台，在天空排成圖案並自動變換。

| 指令 | 說明 |
|---|---|
| `/drone show start <數量> [x y z]` | 在你前方地面排好 4~200 台，倒數後一起升空。不給座標＝飛到你前方約 45 格的高空 |
| `/drone show demo [文字]` | 自動表演：球體 → 愛心 → 星星 → 雙螺旋 → 波浪 → 圓環（→ 你的文字），每個隊形約 12 秒，循環 |
| `/drone show shape <名稱>` | 手動換隊形：`heart` `circle` `star` `sphere` `helix` `wave` |
| `/drone show text <文字>` | 排成文字（建議 150 台以上，文字 4 字以內） |
| `/drone show image <檔名或網址>` | 排成圖片，保留原本顏色 |
| `/drone show size <3~60>` | 隊形半徑（格），預設 14 |
| `/drone show color <RRGGBB>` | 文字顏色（下次 text 生效） |
| `/drone show stop` | 結束表演，無人機飛回降落 |

**範例**
```
/drone show start 120
/drone show demo 新年快樂
/drone show stop
```

**效果**：倒數 3、2、1 → 綠燈閃爍 → 全部一起垂直升空（尾跡）→ 平移到位 → 到位時每台閃一下白光 → 換隊形時全部重新飛行。

**提醒**
- 請在平地上開始（無人機會排在你前方地面）。
- 台數越多、玩家越多，伺服器負擔越大，建議從 50~100 台開始測試。
- 一人同時只能有一場表演。`/drone show` 和單機版 `/drone launch` 互不影響。

---

## 7. 更清楚（像素更多）

| 指令 | 說明 |
|---|---|
| `/drone resolution <24~128>` | 單台無人機畫面的解析度，預設 80（圖片最長邊像素；文字字體＝解析度÷4）。設定後要重新 `write` / `image` 才生效 |
| `/drone scale <0.02~1.0>` | 像素間距。解析度提高後畫面會變大，可把 scale 調小（80 → 約 0.16，128 → 約 0.1） |

- 單機版預設已從 56 像素提高到 80，間距改為 0.16。
- 燈光秀最多可到 **500 台**（`/drone show start 500`），文字與圖片也改用更高解析度取樣，輪廓更清楚。
- 解析度與台數越高，粒子越多，伺服器和玩家電腦越吃力。

## 8. 指令方塊 / 主控台 / function 用法

燈光秀指令（`/drone show ...`）可以直接放進指令方塊，不需要玩家。

- 起點位置＝指令方塊的位置，方向＝指令方塊的朝向。可用 `execute` 指定：
  ```
  execute positioned 100 64 200 rotated 90 0 run drone show start 200
  ```
- 指令方塊（和主控台、function）**共用同一場表演**；玩家自己輸入的則是每人各一場。
- **一定要用「脈衝」模式**，不要用「循環」，否則每 tick 都會重新開始表演。
- 指令方塊裡的指令不用加開頭的 `/`。

**一組按鈕範例（各用一個脈衝指令方塊）**
```
drone show start 200
drone show demo 新年快樂
drone show shape heart
drone show stop
```

**單台無人機也想用指令方塊**：用 `execute as` 指定玩家：
```
execute as @p run drone launch ~ ~60 ~
execute as @p run drone write 歡迎光臨
execute as @p run drone strobe false
```

> 目前所有人都能輸入 `/drone` 指令。如果是公開伺服器，建議搭配權限外掛限制，或只開放指令方塊使用。
