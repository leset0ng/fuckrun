**`com/example/xyp/network/campus/CampusAuthInterceptor.java` 第 53–71 行**

clientId 头 + Bearer token 注入与免鉴权白名单

```java
                if (StringsKt.endsWith$default(strEncodedPath, "/app/auth/" + ((String) it.next()), false, 2, (Object) null)) {
                    z = true;
                    break;
                }
            }
        }
        builderHeader.removeHeader(HttpHeaders.AUTHORIZATION);
        if (!z) {
            CampusBoundAuth campusBoundAuth = (CampusBoundAuth) request.tag(CampusBoundAuth.class);
            if (campusBoundAuth == null || (strInvoke = campusBoundAuth.getToken()) == null) {
                strInvoke = this.tokenProvider.invoke();
            }
            String strCampusAuthorizationHeader = CampusAuthInterceptorKt.campusAuthorizationHeader(strInvoke);
            if (strCampusAuthorizationHeader != null) {
                builderHeader.header(HttpHeaders.AUTHORIZATION, strCampusAuthorizationHeader);
            }
        }
        return chain.proceed(builderHeader.build());
    }
```
