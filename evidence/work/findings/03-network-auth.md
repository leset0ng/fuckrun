# 03 · 网络层 / 鉴权 / 设备标识 / 文件上传通道

> 源码根：`work/jadx/sources`，下文路径均相对该目录。

---

## 1. HTTP 栈、base URL、clientId、超时、拦截器链

### 1.1 常量

```java
// com/example/xyp/network/campus/CampusApiConfig.java:12-18
public static final long CALL_TIMEOUT_SECONDS = 45;
public static final String CLIENT_ID = "428a8310cd442757ae699df5d894f051";
public static final long CONNECT_TIMEOUT_SECONDS = 15;
public static final long READ_TIMEOUT_SECONDS = 30;
public static final long WRITE_TIMEOUT_SECONDS = 30;
private static final String BASE_URL = BuildConfig.CAMPUS_API_BASE_URL;
```

```java
// com/campus/run/BuildConfig.java:8-10
public static final String CAMPUS_API_BASE_URL = "https://xyp.gscakids.com/prod-api/";
public static final String LEGACY_API_BASE_URL = "https://xyp.gscakids.com/";
```

- 线上 API 根：`https://xyp.gscakids.com/prod-api/`（所有 Retrofit 路径都是相对它，如 `app/auth/login`）。
- 旧的 `ApiConfig`（`com/example/xyp/network/ApiConfig.java:19-20`）仍保留 30 分钟 token / 20 分钟刷新阈值常量，但**只被 TokenManager 迁移旧明文 token 使用**，与校园跑主链路无关。

### 1.2 客户端栈

Retrofit2 + OkHttp3 + Gson，无日志拦截器（`NETWORK_LOGGING_ENABLED=false`，`com/campus/run/BuildConfig.java:11`）。

```java
// com/example/xyp/network/campus/CampusClientFactory.java:76
new OkHttpClient.Builder().callTimeout(45L, TimeUnit.SECONDS)
    .connectTimeout(15L, TimeUnit.SECONDS)
    .readTimeout(30L, TimeUnit.SECONDS)
    .writeTimeout(30L, TimeUnit.SECONDS)
    .eventListenerFactory(...)
// :105
}).retryOnConnectionFailure(false).followRedirects(false).build())
  .addConverterFactory(GsonConverterFactory.create()).build();
```

- 强制 baseUrl 以 `/` 结尾、clientId 非空，否则直接抛异常：`CampusClientFactory.java:70-75`。
- `retryOnConnectionFailure(false)` + `followRedirects(false)`：失败不自动重试、不跟 302。
- 事件监听器 → `DiagnosticHttpCallListener`（`CampusClientFactory.java:76-80`），诊断事件回传 `RunDiagnostics`（`CampusApiClient.java:242-246`）。

### 1.3 拦截器链顺序（`buildRetrofit`，`CampusClientFactory.java:82-104`）

| # | 拦截器 | 位置 | 作用 |
|---|---|---|---|
| 1 | `CampusRunRecordRouteInterceptor` | `:82-84`，仅 `enforceRunRecordRoutes=true`（App 客户端 `createAppRetrofit`） | 跑单接口白名单，其他 `app/run/record/**` 一律 `IOException("跑步记录接口已停用")` |
| 2 | `CampusRunNetworkGateInterceptor`（network.campus.offline） | `:85` | 离线跑进行中（`CampusRunNetworkGate.running==true`）时抛 `CampusRunRequestDeferred`，即“跑步中禁止一切请求” |
| 3 | `CampusAuthInterceptor` | `:85` | 注入 `clientId` / `Accept` / `Authorization: Bearer` |
| 4 | `RunDiagnosticInterceptor` | `:85` | 诊断埋点 |
| 5 | 匿名拦截器 | `:85-90` | 给 request 打 `CampusExchangeBudget` tag（每次调用只允许真正发出一次） |
| 6 | **network** 拦截器 | `:91-104` | `compareAndSet(false,true)` 失败即 `IOException("Campus API attempt already sent")`，防 OkHttp 内部重试导致重复扣减/重复兑换 |

`CampusRunRecordRouteInterceptor` 白名单细节：

```java
// com/example/xyp/network/campus/CampusRunRecordRouteInterceptor.java:37,46,48,51
... equals("app") && ...("run") && ...("record")
POST 且 listDrop == ["submit"]                                  // 离线跑批量提交
GET  且 ( ["list"] 或 [<recordId>] )                             // 列表 / 详情
GET  且 ( ["evidence", <recordId>] )                             // 证据列表
else throw new IOException("跑步记录接口已停用");
```

`createAppRetrofit` → `buildRetrofit(...,true)`（`CampusClientFactory.java:35-43`），`CampusApiClient` 用的就是它（`CampusApiClient.java:218`），所以**线上全部请求都过这层白名单**。

---

## 2. 鉴权：header、clientId、401、过期策略

### 2.1 Header 名与写法

```java
// com/example/xyp/network/campus/CampusAuthInterceptor.java:26,42
public static final String HEADER_CLIENT_ID = "clientId";
Request.Builder builderHeader = request.newBuilder()
        .header(HEADER_CLIENT_ID, this.clientId)
        .header(HttpHeaders.ACCEPT, "application/json");   // Accept: application/json
```

```java
// com/example/xyp/network/campus/CampusAuthInterceptor.java:59,65-68
builderHeader.removeHeader(HttpHeaders.AUTHORIZATION);     // 先无条件剥离调用方自带 Authorization
if (!z) {                                                  // z = 免鉴权路径
    ... = tokenProvider.invoke();                          // 或被 CampusBoundAuth tag 覆盖
    String h = CampusAuthInterceptorKt.campusAuthorizationHeader(strInvoke);
    if (h != null) builderHeader.header(HttpHeaders.AUTHORIZATION, h);
}
```

- token header：`Authorization: Bearer <token>`（`CampusAuthInterceptorKt.java:26`）。
- 归一化：自动剥掉重复的 `Bearer ` 前缀、trim、空串/纯 `Bearer` 视为无 token（`CampusAuthInterceptorKt.java:15-24`），所以服务端只会收到单层 `Bearer`。
- clientId 双通道：header `clientId: 428a8310cd442757ae699df5d894f051`（`CampusAuthInterceptor.java:42`）**同时**放进登录/注册请求体 `clientId` 字段（`CampusAuthRepository.java:261,330,390`）。
- 免鉴权（不带 Authorization）路径：`/app/appRelease/current`、`/app/auth/login`、`/app/auth/loginByAccount`、`/app/auth/register`（`CampusAuthInterceptor.java:45-57`）。
- 单请求 token 覆盖：`CampusBoundAuth` tag（`com/example/xyp/network/campus/CampusBoundAuth.java:12-17`），用于“用别人的 token 查数据”场景。

### 2.2 Token 存储与过期

```java
// com/example/xyp/network/campus/CampusSessionStore.java:88
public static final String PREFS_NAME = "campus_api_session";
// :104-122
String accessToken = data.getAccessToken();
EncryptedValue ev = encrypt(accessToken);
long expireInSeconds = data.getExpireInSeconds() > 0
        ? (data.getExpireInSeconds() * 1000) + System.currentTimeMillis() : 0;
editor.putString(KEY_ENCRYPTED_TOKEN, ev.getPayload())      // "encrypted_access_token"
      .putString(KEY_TOKEN_IV, ev.getIv())                  // "access_token_iv"
      .putLong(KEY_EXPIRES_AT, expireInSeconds)             // "expires_at" 绝对毫秒时间戳
      ...
```

- 加密：AndroidKeyStore 里 `campus_api_access_token_v1` 别名 + `AES/GCM/NoPadding`，token 与 IV 分别 Base64 存入普通 SharedPreferences（`CampusSessionStore.java:43-46,302-318,323-336`）。
- 过期判定：读取时若 `now >= expires_at` 即 `clearToken()` 并返回 null（`CampusSessionStore.java:125-129`）——**客户端本地主动过期，不做静默续签**。
- 过期时间来自服务端登录响应 `expire_in`（`CampusLoginData.java:25-26`，字段 `@SerializedName("expire_in")`）。
- tokenProvider 注入：`XypApplication.initNetworkLayer` → `campusSessionStore.getAccessToken()`（`XypApplication.java:73-86`）。
- **没有 OkHttp `Authenticator` / 刷新接口**：`CampusClientFactory` 未设置 `authenticator(...)`；`TokenManager.updateToken` 只打日志“Token 续签成功”（`com/example/xyp/network/TokenManager.java:118-121`），属于旧遗留通道，主链路未调用。

### 2.3 401 处理（两条路径）

1) 业务层（`code` 401，HTTP 仍 200）：`CampusApiResponse.isSuccess()` 仅当 `code==0||code==200`（`model/CampusApiResponse.java:104-107`），因此 401 会落进各 repository 的 failure 分支。登录相关 401 → **清空会话**：

```java
// com/example/xyp/network/campus/repository/CampusAuthRepository.java:1298-1308
if (!response.isSuccess() || data == null || ...) {
    if (response.getCode() == 401) this.sessionStore.clear();
    ... fallbackMessage = "登录认证失败，请重新登录";
}
```

2) 传输层（HTTP 401 → `HttpException`）：`CampusAuthRepository.call()` 统一捕获，401 清会话并给出“登录状态已失效，请重新登录（账号可能已在其他设备登录）”（`CampusAuthRepository.java:1400-1412, 1423-1435`）；`CampusMultipartFileRepository` 的每个 failure/HttpFailure 分支都对 401 调 `onUnauthorized`（`CampusMultipartFileRepository.java:637-690`），默认构造下该回调是空实现（`:168-176`），文案为“登录状态已过期，请重新登录”（`:706-708`）。

---

## 3. 设备标识

```java
// com/example/xyp/network/campus/CampusDeviceIdentity.java:29-49
new PrivacyConsentManager(context).requireAcceptedCurrentVersion();   // :31 未同意直接抛异常
Settings.Secure.getString(context.getContentResolver(), "android_id")  // :35
return new CampusLoginDeviceInfo(
    CampusLoginDeviceInfoKt.resolveCampusDeviceId(androidId, fallback),  // :42
    trim(Build.MANUFACTURER + " " + Build.MODEL),                        // :48
    BuildConfig.VERSION_NAME);                                           // :48
```

- **deviceId**：
  - 首选 `Settings.Secure.ANDROID_ID`（`CampusDeviceIdentity.java:35`），取值失败（异常/空）→ fallback。
  - fallback = `SharedPreferences("campus_device_identity").getString("fallback_id")`，没有就 `UUID.randomUUID()` 并 `commit()` 落盘，写盘失败抛 `IllegalStateException("无法保存本机设备标识，请重试")`（`CampusDeviceIdentity.java:57-77`）。
  - 黑名单：`unknown`、`android-unknown`、`9774d56d682e549c`（模拟器/默认值）一律视为无效并走 fallback（`CampusLoginDeviceInfoKt.java:23-27`）。
- **deviceModel** = `Build.MANUFACTURER + " " + Build.MODEL`（如 `Xiaomi 23127PN0CC`），trim 后上报。
- **appVersion** = `BuildConfig.VERSION_NAME` = `1.7.11`（`com/campus/run/BuildConfig.java:14`）。
- 登录时**只额外上报这三项**，没有 IMEI/MAC/序列号/经纬度/BSSID；验证方式见第 5 节请求体字段全集。
- 数据类只有 3 个字段且 `toString()` 被打码为 `CampusLoginDeviceInfo([REDACTED])`（`CampusLoginDeviceInfo.java:87-89`）。

---

## 4. 文件 / 图片上传通道

### 4.1 两条通道 + 分流阈值

```java
// com/example/xyp/network/campus/repository/CampusAttachmentUploadCoordinator.java:14,39-42
public static final long DEFAULT_MULTIPART_THRESHOLD_BYTES = 10485760;   // 10 MiB
if (cmd.getFile().length() >= this.multipartThresholdBytes) {
    return this.multipartRepository.upload(new CampusMultipartUploadCommand(...), continuation);
}
return this.normalRepository.upload(cmd, continuation);                  // 走单请求 POST app/files
```

- 单请求通道：`POST app/files`，`@Multipart`，query `purpose`、`businessId`，part 名固定 `file`
  ```java
  // service/CampusAppealService.java:34-36
  @POST("app/files") @Multipart
  Object uploadFile(@Query("purpose") String purpose, @Query("businessId") String businessId, @Part MultipartBody.Part file, ...);
  ```
  证据照片同接口：`service/CampusRunEvidenceService.java:31-33`（`uploadPhoto`）。
- 分片通道：4 个接口（`service/CampusMultipartFileService.java:21-32`）：

| 接口 | 方法/路径 | 参数 |
|---|---|---|
| init | `POST app/files/multipart/init` | query `fileName`、`fileSize`(long)、`contentType`、`purpose`、`businessId` |
| part | `POST app/files/multipart/part` `@Multipart` | query `uploadId`、`partNumber`(int)，part 名 `file` |
| complete | `POST app/files/multipart/complete` | query `uploadId` |
| abort | `POST app/files/multipart/abort` | query `uploadId` |

### 4.2 分片大小、重试、切片实现

- **分片大小由服务端 init 响应决定**：`CampusMultipartInitDto.partSize`（`model/CampusMultipartInitDto.java:19-20`，JSON 字符串），必须是正整数否则 `"分片大小无效"`（`CampusMultipartFileRepository.java:226-234`）。客户端没有硬编码 chunk size。
- init 还返回 `uploadId`（空则 `"uploadId 无效"`）与 `objectKey`（`CampusMultipartInitDto.java:16-23`）。
- 单个分片最多尝试 3 次（`MAX_PART_ATTEMPTS = 3`，`CampusMultipartFileRepositoryKt.java:17`）。
- 每次 part 前校验：`uploadId` 非空、`partNumber>0`、`offset>=0`、`length>0`、`offset+length <= file.length()`，否则 `"分片参数无效"`（`CampusMultipartFileRepository.java:362-364`）。
- 服务端回的分片序号必须与请求一致，否则 `"后台返回了错误的分片序号"`；成功取 `etag`（`CampusMultipartFileRepository.java:344-356`）。
- 切片读取：`RandomAccessFile.seek(offset)` + 8 KiB 缓冲顺序写 sink（`repository/FileSliceRequestBody.java:48-64`）；文件长度与 contentLength 不符时报 `"附件在分片上传期间被修改"`。
- 整体编排 `upload()` 的字节码被 jadx 判为无法反编译（`CampusMultipartFileRepository.java:578-589`，`JadxOverflowException`），但从协程调试元数据可见挂起点顺序为 init → 循环 part → complete → abort，局部变量含 `partNumber / length / partResult / completed / error`（`CampusMultipartFileRepository.java:107`）；失败/取消时调用 `abort(uploadId)`（`CampusMultipartFileRepository.java:623`）。
- 失败文案：401 → `"登录状态已过期，请重新登录"`，404 → `"后台尚未开放<动作>接口"`（`CampusMultipartFileRepository.java:706-713`）。

### 4.3 purpose 取值

```java
// repository/CampusMultipartFileRepositoryKt.java:30
SetsKt.setOf("APPROVAL", "APPEAL", "EVENT", "AVATAR", "FACE").contains(purpose)
```

- 合法集合：`APPROVAL / APPEAL / EVENT / AVATAR / FACE`（大小写敏感），否则 `"附件用途无效"`。
- 默认值：单请求通道默认 `"APPEAL"`（`repository/CampusFileUploadCommand.java:120`），分片通道默认 `"APPROVAL"`（`repository/CampusMultipartUploadCommand.java:120`）。
- 实际调用：校园审批附件 `"APPROVAL"`（`com/campus/run/StudentApprovalFeatureKt$StudentApprovalFeature$7$10$1$1$uploadedUrl$upload$1.java:56`）；申诉附件传 null 由默认值补 `"APPEAL"`（`com/campus/run/AppealFeatureKt$AppealFeature$8$5$1$1$fileIds$upload$1.java:53`）；人脸/跑步证据 `"FACE"`（`repository/CampusRunEvidenceRepository.java:476`）。

---

## 5. 登录 / 注册完整请求字段（含 `@SerializedName`）

### 5.1 `POST app/auth/login` → `CampusPasswordLoginRequest`

| JSON 字段 | Java 字段 | 证据 |
|---|---|---|
| `clientId` | clientId | `model/CampusPasswordLoginRequest.java:20` |
| `grantType` | grantType | `:29`（默认值 `"password"`，`:155`） |
| `phonenumber` | phoneNumber | `:35`（注意：无下划线、无驼峰 `phoneNumber`） |
| `password` | password | `:32` |
| `deviceId` | deviceId | `:23` |
| `deviceModel` | deviceModel | `:26` |
| `appVersion` | appVersion | `:17` |

### 5.2 `POST app/auth/loginByAccount` → `CampusAccountLoginRequest`

| JSON 字段 | 证据 |
|---|---|
| `clientId` | `model/CampusAccountLoginRequest.java:23` |
| `grantType`（默认 `"password"`） | `:35`、`:65` |
| `account` | `:17` |
| `password` | `:38` |
| `code`（短信验证码，实参传 null） | `:26` |
| `uuid`（验证码 uuid，实参传 null） | `:41` |
| `deviceId` | `:29` |
| `deviceModel` | `:32` |
| `appVersion` | `:20` |

实参构造：`new CampusAccountLoginRequest(CLIENT_ID, null, account, password, null, null, deviceId, deviceModel, appVersion, ...)`（`repository/CampusAuthRepository.java:261`）。

### 5.3 `POST app/auth/register` → `CampusStudentRegisterRequest`

| JSON 字段 | 类型 | 证据 |
|---|---|---|
| `clientId` | String | `model/CampusStudentRegisterRequest.java:23` |
| `grantType`（默认 `"password"`） | String | `:38`、`:201` |
| `code` | String（图形/验证码） | `:26` |
| `uuid` | String | `:59` |
| `schoolId` | long | `:50` |
| `campusId` | long | `:17` |
| `collegeId` | long | `:29` |
| `majorId` | long | `:41` |
| `gradeId` | long | `:35` |
| `classId` | long | `:20` |
| `studentNo` | String | `:56` |
| `studentName` | String | `:53` |
| `phonenumber` | String | `:47` |
| `password` | String | `:44` |
| `confirmPassword` | String | `:32` |

注册**不上报** deviceId/deviceModel/appVersion（字段表即全集）。实参见 `repository/CampusAuthRepository.java:390`。
短信登录在客户端直接被拒：`"当前校园跑后台暂不支持短信登录，请使用手机号和密码登录"`（`repository/CampusAuthRepository.java:344-347`）。

### 5.4 登录响应

`CampusLoginData`：`access_token`、`expire_in`、`studentId`、`studentNo`、`studentName`、`schoolId`、`client_id`、`campusCardNo`、`facePhoto`、`semesterId`（`model/CampusLoginData.java:16-44`）；成功后 `saveLogin(data)` 落盘（`CampusAuthRepository.java:1311`）。

---

## 6. 隐私同意：不勾选同意时被阻断的请求

`PrivacyConsentManager`：`CURRENT_VERSION=2`，SharedPreferences 名 `privacy_consent`，key `accepted_version`，未达成版本就抛 `IllegalStateException("请先阅读并同意隐私政策")`（`com/example/xyp/privacy/PrivacyConsentManager.java:13-15,24-31`）。

`requireAcceptedCurrentVersion()` 的全部调用点：

| 调用点 | 阻断效果 |
|---|---|
| `com/example/xyp/XypApplication.java:47`（`initializeAfterPrivacyConsent` 首行） | 未同意时 **`initNetworkLayer()` 永远不会执行**（`XypApplication.java:69`），`CampusApiClient` 的 deviceInfoProvider / tokenProvider 保持默认“返回 null”实现（`CampusApiClient.java:43-54`），即没有任何 token 和 deviceId 可用 → 所有业务接口实质不可用 |
| `com/example/xyp/network/campus/CampusDeviceIdentity.java:31`（`current()` 首行） | 登录时取设备信息直接抛异常 → 登录/注册请求构造阶段失败（`CampusAuthRepository.java:251-261,322-330` 均先 `deviceInfo.invoke()`） |
| `com/example/xyp/util/DeviceFingerprintCollector.java:314` | 设备指纹采集（反作弊数据源）被阻断 |

启动门禁本身：

```java
// com/example/xyp/XypApplication.java:38-42
public void onCreate() {
    super.onCreate();
    if (new PrivacyConsentManager(this).hasAcceptedCurrentVersion()) {
        initializeAfterPrivacyConsent();
    }
}
```

用户点“同意”后：`acceptCurrentVersion()` 写盘 + `initializeAfterPrivacyConsent()`（`com/campus/run/PrivacyConsentFeatureKt.java:157-161`），此时才打开 `campus_api_session` 会话存储（token 经 AndroidKeyStore AES/GCM 加密）、配置 tokenProvider、初始化网络层（`XypApplication.java:73-86`）。
另有旁路守卫：定位前台服务与临时缓存 Worker 也会检查同意状态（`com/example/xyp/location/LocationForegroundService.java:715,746,759`；`com/example/xyp/diagnostics/TemporaryCacheCleanupWorker.java:45`）。
