package org.ruoyi.common.web.interceptor;

import cn.hutool.core.io.IoUtil;
import cn.hutool.core.map.MapUtil;
import cn.hutool.core.util.ObjectUtil;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.time.StopWatch;
import org.ruoyi.common.core.utils.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.common.web.filter.RepeatedlyRequestWrapper;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.ModelAndView;

import java.io.BufferedReader;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * web的调用时间统计拦截器
 *
 * @author Lion Li
 * @since 3.3.0
 */
@Slf4j
public class PlusWebInvokeTimeInterceptor implements HandlerInterceptor {

    private final static ThreadLocal<StopWatch> KEY_CACHE = new ThreadLocal<>();
    private static final Pattern BASE64_ATTACHMENT_FIELD = Pattern.compile(
        "(\\\"base64Data\\\"\\s*:\\s*\\\")[^\\\"]*(\\\")"
    );

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // 智能填单前端每 3 秒轮询一次任务状态。该请求不是业务链路节点，
        // 避免大量开始/结束请求日志淹没 RAG、重排和模型调用日志。
        if (isIndustryFundRecognitionPolling(request)) {
            return true;
        }
        String url = request.getMethod() + " " + request.getRequestURI();

        // 打印请求参数
        if (isJsonRequest(request)) {
            String jsonParam = "";
            if (request instanceof RepeatedlyRequestWrapper) {
                BufferedReader reader = request.getReader();
                jsonParam = IoUtil.read(reader);
            }
            log.info("[PLUS]开始请求 => URL[{}],参数类型[json],参数:[{}]", url, redactImageBase64(jsonParam));
        } else {
            Map<String, String[]> parameterMap = request.getParameterMap();
            if (MapUtil.isNotEmpty(parameterMap)) {
                String parameters = JsonUtils.toJsonString(parameterMap);
                log.info("[PLUS]开始请求 => URL[{}],参数类型[param],参数:[{}]", url, parameters);
            } else {
                log.info("[PLUS]开始请求 => URL[{}],无参数", url);
            }
        }

        StopWatch stopWatch = new StopWatch();
        KEY_CACHE.set(stopWatch);
        stopWatch.start();

        return true;
    }

    @Override
    public void postHandle(HttpServletRequest request, HttpServletResponse response, Object handler, ModelAndView modelAndView) throws Exception {

    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) throws Exception {
        StopWatch stopWatch = KEY_CACHE.get();
        if (ObjectUtil.isNotNull(stopWatch)) {
            stopWatch.stop();
            log.info("[PLUS]结束请求 => URL[{}],耗时:[{}]毫秒", request.getMethod() + " " + request.getRequestURI(), stopWatch.getDuration().toMillis());
            KEY_CACHE.remove();
        }
    }

    /**
     * 判断本次请求的数据类型是否为json
     *
     * @param request request
     * @return boolean
     */
    private boolean isJsonRequest(HttpServletRequest request) {
        String contentType = request.getContentType();
        if (contentType != null) {
            return StringUtils.startsWithIgnoreCase(contentType, MediaType.APPLICATION_JSON_VALUE);
        }
        return false;
    }

    private boolean isIndustryFundRecognitionPolling(HttpServletRequest request) {
        return "GET".equalsIgnoreCase(request.getMethod())
            && request.getRequestURI().matches(".*/industry-fund/draft/recognition/\\d+/?$");
    }

    /** 避免聊天附件的 Base64 正文进入访问日志。 */
    private String redactImageBase64(String json) {
        if (StringUtils.isBlank(json) || !json.contains("\"base64Data\"")) {
            return json;
        }
        Matcher matcher = BASE64_ATTACHMENT_FIELD.matcher(json);
        StringBuffer redacted = new StringBuffer();
        while (matcher.find()) {
            int payloadLength = matcher.group().length() - matcher.group(1).length() - matcher.group(2).length();
            matcher.appendReplacement(redacted, Matcher.quoteReplacement(
                matcher.group(1) + "[ATTACHMENT_BASE64_REDACTED,length=" + payloadLength + "]" + matcher.group(2)
            ));
        }
        matcher.appendTail(redacted);
        return redacted.toString();
    }

}
