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
