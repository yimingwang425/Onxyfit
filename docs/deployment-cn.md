# 中国大陆正式上线

写于 2026-12-30。规定会变，办理前以主管部门和云厂商的页面为准；标了“没查到”的，不要当成结论。

## 现在的海外部署能不能用

- **给朋友试用可以，但不稳定。** Vercel 没有大陆节点，也不支持备案；`*.vercel.app` 可能打不开，自己的域名情况好一些（[Vercel 说明](https://vercel.com/kb/guide/accessing-vercel-hosted-sites-from-mainland-china)）。
  Railway 的默认域名也有大陆打不开的反馈（[讨论](https://station.railway.com/questions/domain-test1122-up-railway-app-is-inacce-cd93bbf6)）。
- **正式面向大陆不行。** App 备案要求用大陆的服务器（[阿里云说明](https://help.aliyun.com/zh/icp-filing/basic-icp-service/support/basics-about-icp-filling-for-apps)），没有备案号，应用商店上不了。
  而且健康数据存在境外，要另外处理数据出境的要求。

海外部署留着给海外用户，大陆单独一套，两边的数据库不互通。

## 要办的事（前两件决定后面的速度，先问）

| 事 | 说明 |
|---|---|
| 主体：个人还是公司 | 涉及收费、AI 登记和各商店的要求。**个人能不能办生成式 AI 登记，没查到**，要问当地网信办 |
| 域名 | 只有工信部批准的后缀能备案（[腾讯云说明](https://cloud.tencent.com/document/product/243/18905)）。`.app` **没有确认能备案**，有旧资料说不行。准备一个 `.com` 或 `.cn`，在大陆云厂商做实名 |
| 大陆云服务器 | 阿里云、腾讯云都可以。备案对服务器购买时长有要求，下单前看清楚 |
| 网站和 App 备案 | 通过云厂商提交，省级管理局 20 个工作日内决定（[工信部通知](https://www.gov.cn/zhengce/zhengceku/202308/content_6897341.htm)）。备案号要显示在 App 和网站上：网站填 `site.ts` 的 `LINKS.icp`，App 里的位置还没做 |
| 生成式 AI 登记 | 直接调用已备案的模型，向省级网信办登记，并在产品里写明模型名称和备案号（[网信办公告](https://www.cac.gov.cn/2024-04/02/c_1713729983803145.htm)）。办理时长没查到 |
| 协议和隐私政策 | 补运营者信息，请律师审。重点是敏感个人信息的单独同意 |
| 应用商店 | 苹果中国区对部分 App 要求填备案号（[苹果说明](https://developer.apple.com/help/app-store-connect/reference/app-information/app-information)）。国内安卓各商店的材料（软著、企业资质等）要逐家确认 |

## 服务器怎么装

全部服务装在一台机器上：`deploy/docker-compose.yml`，包含网站、后端、模型网关、数据库、每晚备份，HTTPS 证书自动申请。
实测启动后约占 570MB 内存；建议 2 核 4G 起步，构建时更吃内存。

1. 域名解析：`example.com`、`www.example.com`、`api.example.com` 都指向服务器。备案通过前，大陆服务器上的域名打不开。
2. 服务器装 Docker，放行 80 和 443 端口，下载代码。
3. 填配置：

```bash
cd deploy && cp .env.example .env && nano .env
```

4. 启动：

```bash
docker compose up -d --build
```

5. 检查：

```bash
docker compose ps && curl https://api.example.com/management/health
```

大陆拉镜像和依赖会慢，或者拉不到：给 Docker 配云厂商的镜像加速；构建时可以换源：

```bash
docker compose build --build-arg NPM_REGISTRY=https://registry.npmmirror.com --build-arg PIP_INDEX=https://mirrors.aliyun.com/pypi/simple/
```

后端用 Maven 下载依赖，也可能要配镜像。实在慢，就在别处构建好镜像再传上去。

**更新**：`git pull` 后重新执行第 4 步。**备份**在 `deploy/backups/`，保留 14 天，要再拷一份到别处。恢复到一个空库：

```bash
docker compose exec -T db pg_restore -U onyxfit -d onyxfit --clean --if-exists < backups/onyxfit-日期.dump
```

**App** 要单独打一个大陆版安装包：`environment.prod.ts` 的 `apiUrl` 换成大陆的地址。

## 验证到哪一步

- 已验证（2026-12-30，一台 Linux 上用 Docker）：全部服务启动，数据库自动建表，网站各地址、HTTPS、跨域、备份和恢复都正常。
- 没验证：真的大陆服务器、换源后的构建、真实域名的证书、Resend 在大陆服务器上能不能稳定发信。Resend 是海外服务，不稳定就换阿里云或腾讯云的邮件服务，要改一点代码。
