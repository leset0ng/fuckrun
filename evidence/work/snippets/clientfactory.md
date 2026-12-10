**`com/example/xyp/network/campus/CampusClientFactory.java` 第 81–105 行**

OkHttp 拦截器链装配

```java
        });
        if (enforceRunRecordRoutes) {
            builderEventListenerFactory.addInterceptor(new CampusRunRecordRouteInterceptor());
        }
        Retrofit retrofitBuild = new Retrofit.Builder().baseUrl(baseUrl).client(builderEventListenerFactory.addInterceptor(new CampusRunNetworkGateInterceptor()).addInterceptor(new CampusAuthInterceptor(clientId, tokenProvider)).addInterceptor(new RunDiagnosticInterceptor(diagnostics)).addInterceptor(new Interceptor() { // from class: com.example.xyp.network.campus.CampusClientFactory$buildRetrofit$$inlined$-addInterceptor$1
            @Override // okhttp3.Interceptor
            public final Response intercept(Interceptor.Chain chain) {
                Intrinsics.checkNotNullParameter(chain, "chain");
                return chain.proceed(chain.request().newBuilder().tag(CampusExchangeBudget.class, new CampusExchangeBudget()).build());
            }
        }).addNetworkInterceptor(new Interceptor() { // from class: com.example.xyp.network.campus.CampusClientFactory$buildRetrofit$$inlined$-addNetworkInterceptor$1
            @Override // okhttp3.Interceptor
            public final Response intercept(Interceptor.Chain chain) throws IOException {
                Intrinsics.checkNotNullParameter(chain, "chain");
                Request request = chain.request();
                Object objTag = request.tag(CampusExchangeBudget.class);
                if (objTag == null) {
                    throw new IllegalStateException("Required value was null.".toString());
                }
                if (!((CampusExchangeBudget) objTag).getSent().compareAndSet(false, true)) {
                    throw new IOException("Campus API attempt already sent");
                }
                return chain.proceed(request);
            }
        }).retryOnConnectionFailure(false).followRedirects(false).build()).addConverterFactory(GsonConverterFactory.create()).build();
```
