# Particle Drone (Fabric 1.21.11)

指令：
- /drone spawn | remove | follow | stay | goto <x y z>
- /drone write <文字>        （用 | 換行）
- /drone color <RRGGBB>      （下次 write 生效）
- /drone image <檔名或網址>   （檔案放 config/particledrone/images/）
- /drone scale <0.02~0.3>    （像素間距）
- /drone clear

建置：./gradlew build  →  build/libs/particle-drone-1.0.0.jar
若沒有 gradle wrapper：到 https://fabricmc.net/develop 產生 1.21.11 範本，把 src/ 和 build.gradle、gradle.properties 覆蓋進去即可。
