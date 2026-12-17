# 13 加快开屏出现并平滑指针与主页过渡

**Type:** performance
**Status:** claimed
**Blocked by:** None

## 验收标准

- 保留单段完整开屏，尽早显示 Logo，减少等待。
- 在主页加载阶段让指针连续小幅转动，避免突然跨越大角度。
- 在主页可绘制后再渐变过渡，保留开关和提醒抢占。

## Comments

1.2.4 用户反馈指针跳动、主页突然出现，Logo 仍稍慢。ADB 未列出设备。

## Answer
