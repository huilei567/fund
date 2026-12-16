## 快速上手

### 1. 开发

```
npm install
npm run start
```

### 2. 构建

```
npm run build
npm run release
```

产物为 `dist/com.huilei567.fundband.debug.<version>.rpk`（回写到本工程 `dist/` 目录）。

构建注意：`aiot build` 的 rspack 编译在进程带 `NODE_OPTIONS` 注入（例如 Agent 沙箱的 node 文件系统代理）时，
会静默丢掉内层入口的资产，表现为 RPK 只有 `app.js`。此时改用 `NODE_OPTIONS= npm run build`，
并用 `unzip -l dist/*.rpk` 确认 `app.js`、`pages/index/index.js`、`pages/detail/detail.js` 同时存在。

### 4. 代码规范化配置
代码规范化可以帮助开发者在git commit前进行代码校验、格式化、commit信息校验

使用前提：必须先关联git

macOS or Linux
```
sh husky.sh
```

windows
```
./husky.sh
```


## 了解更多

你可以通过我们的[官方文档](https://iot.mi.com/vela/quickapp)熟悉和了解快应用。
