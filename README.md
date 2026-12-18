# ThreeBodyPaper

Paper 1.20.1 的二维三体引力粒子模拟插件。模拟参考工作区 `three-body-sim/ThreeBody3D.java`：三颗等质量天体、G=1、软化引力与 Velocity Verlet 积分；Figure-8 使用相同的经典初始位置和速度。随机模式生成二维随机位置/速度并归零质心与总动量。

## 命令

- `/threebody figure8 [public|private]`：在玩家当前位置启动经典 8 字形模拟，默认仅自己可见。
- `/threebody random [public|private]`：启动随机二维三体模拟。
- `/threebody public`：将当前模拟切换为附近玩家可见。
- `/threebody private`：将当前模拟切换为仅自己可见。
- `/threebody stop`：停止玩家自己的模拟。
- `/threebody status`：查看运行状态。
- `/threebody help`：查看命令。
- 命令别名：`/tb`

模拟平面固定在启动时的水平面（Y=玩家启动高度+1.8），因此不影响方块或实体。红、绿、蓝粒子分别表示三个天体；天体位置额外显示短轨迹。粒子只在模拟原点和玩家附近 28 格范围内发送。玩家退出、换世界或插件卸载时会停止对应任务。每位玩家最多运行一个模拟。

## 构建

要求 Java 17 或更高版本（Paper 1.20.1 的运行时要求）。在此目录执行：

```bat
mvn clean package
```

生成的插件位于 `target/ThreeBodyPaper-1.0.0.jar`。将其放入 Paper 1.20.1 服务端的 `plugins` 目录后启动服务器。
