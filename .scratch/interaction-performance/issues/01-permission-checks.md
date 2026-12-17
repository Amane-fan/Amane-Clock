# 01: 解除权限检查对界面的阻塞

**Type:** performance

**What to build:** 进入三个主页时先显示可操作内容，权限状态就绪后再更新提示。

**Blocked by:** None (can start immediately)

**Status:** ready-for-agent

关联用户故事 2、3、4、14

## 验收标准

- [ ] 首次和反复切换三页时，即使权限查询慢，仍可点击其他控件。
- [ ] 检查中不误报权限正常。限制通知、精确调度或全屏提醒后从系统返回，提示准确更新，恢复授权后旧提示消失。
- [ ] 切页期间返回的旧结果不能覆盖最新状态。实际调度仍检查当前权限。

## Comments

## Answer
