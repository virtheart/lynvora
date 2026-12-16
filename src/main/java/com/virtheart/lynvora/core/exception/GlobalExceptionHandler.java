package com.virtheart.lynvora.core.exception;

import cn.dev33.satoken.exception.NotLoginException;
import cn.dev33.satoken.exception.NotPermissionException;
import cn.dev33.satoken.exception.NotRoleException;
import cn.dev33.satoken.stp.StpUtil;
import com.virtheart.lynvora.core.web.Result;
import com.virtheart.lynvora.entity.vo.ResumeAccessVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import software.amazon.awssdk.awscore.exception.AwsServiceException;

/**
 * 全局异常出口：所有未预期的失败都变成 {@link Result} 那一个形状，HTTP 状态码与 {@code code} 同值。
 *
 * <p>把 Sa-Token 的三种鉴权异常在这里收口，业务代码就不必自己 try——拦截器抛出的异常同样走
 * HandlerExceptionResolver 这条链，不必为它单开一套处理。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    /**
     * 业务主动失败：状态码由抛出方决定，原样转成响应。
     */
    @ExceptionHandler(BizException.class)
    public Result<Void> handleBiz(BizException ex) {
        // 业务失败（额度不足、确认已过期、并发闸挡住…）以前完全不留痕：
        // 前端只看到一句提示，服务端连「这件事发生过」都查不到。
        // 4xx 用 WARN 是有意的——这类失败不是 bug，但必须可追溯，不能进 error 文件稀释真正的异常；
        // 5xx 是内部故障穿了业务的外衣，按 ERROR 记，经 sentry-logback 桥自动上报。
        if (ex.getStatus() >= 500) {
            log.error("业务失败(服务端): {} status={} user={} msg={}",
                requestLine(), ex.getStatus(), currentUserId(), ex.getMessage(), ex);
        } else {
            log.warn("业务失败: {} status={} user={} msg={}",
                requestLine(), ex.getStatus(), currentUserId(), ex.getMessage());
        }
        return Result.fail(ex.getStatus(), ex.getMessage());
    }

    /** 当前请求的「方法 + 路径」；不在请求线程里（定时任务、异步回调）时给 "-" */
    private static String requestLine() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servlet) {
            return servlet.getRequest().getMethod() + " " + servlet.getRequest().getRequestURI();
        }
        return "-";
    }

    /** 登录 id：未登录、上下文未就绪时一律 "-"，打日志不能反过来把原始错误盖掉 */
    private static String currentUserId() {
        try {
            Object id = StpUtil.getLoginIdDefaultNull();
            return id == null ? "-" : String.valueOf(id);
        } catch (RuntimeException ignored) {
            return "-";
        }
    }

    /**
     * 简历额度/会员/只读拦截：HTTP 403 已表达“不可执行”，
     * {@code data.reason} 只告诉前端该弹升级卡还是续费提示。
     */
    @ExceptionHandler(ResumeAccessException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result<ResumeAccessVO> handleResumeAccess(ResumeAccessException ex) {
        log.info("简历能力被拦截: reason={}", ex.getReason());
        return Result.fail(HttpStatus.FORBIDDEN.value(), ex.getMessage(),
            new ResumeAccessVO(ex.getReason(), ex.getQuota()));
    }

    /**
     * 未登录与登录过期统一成一句 401：前端只有一条应对动作（跳登录页），不需要区分原因项。
     */
    @ExceptionHandler(NotLoginException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<Void> handleNotLogin(NotLoginException ex) {
        return Result.fail(HttpStatus.UNAUTHORIZED.value(), "未登录或登录已过期");
    }

    /**
     * 角色或权限不足：403。与 401 分开是因为重新登录解决不了它。
     */
    @ExceptionHandler({NotRoleException.class, NotPermissionException.class})
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result<Void> handleNoRights(Exception ex) {
        log.warn("权限校验未通过: {}", ex.getMessage());
        return Result.fail(HttpStatus.FORBIDDEN.value(), "没有访问权限");
    }

    /**
     * 入参校验失败：取第一个字段的提示回给用户，多个错误同时摆出来也只会先改第一个。
     */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleInvalidBody(MethodArgumentNotValidException ex) {
        FieldError first = ex.getBindingResult().getFieldErrors().stream().findFirst().orElse(null);
        String message = first == null ? "参数不合法" : first.getField() + " " + first.getDefaultMessage();
        return Result.fail(HttpStatus.BAD_REQUEST.value(), message);
    }

    /**
     * 容器入参校验失败（List 之类的批量入参）。
     *
     * <p>Spring 7 起 {@code @Valid} 放在容器上抛的是 {@link HandlerMethodValidationException}
     * 而不是 {@link MethodArgumentNotValidException}——不接它就会掉到兜底 500，
     * 明明是调用方传错了，却报成服务端异常。
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleContainerInvalid(HandlerMethodValidationException ex) {
        return Result.fail(HttpStatus.BAD_REQUEST.value(), "请求参数不合法");
    }

    /**
     * 唯一键冲突（409）：服务层的查重挡不住并发窗口，最后一步由数据库的约束判定，这里把库的话翻译成人话。
     */
    @ExceptionHandler(DuplicateKeyException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public Result<Void> handleDuplicate(DuplicateKeyException ex) {
        log.warn("唯一键冲突: {}", ex.getMostSpecificCause().getMessage());
        return Result.fail(HttpStatus.CONFLICT.value(), "该值已被占用");
    }

    /**
     * 超过 multipart 上限：Spring 在进控制器之前就拦下了，这里翻成与其它 400 一样可读的一句话。
     * 上限本身只在 {@code spring.servlet.multipart} 一处定义，服务层不做二次判断。
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleTooLarge(MaxUploadSizeExceededException ex) {
        log.warn("上传超过大小上限: {}", ex.getMaxUploadSize());
        return Result.fail(HttpStatus.BAD_REQUEST.value(), "文件超过大小上限");
    }

    /**
     * 路径不存在：翻成 404。
     *
     * <p>不接这个异常它会落到兜底变成 500——前端拿着 500 只会提示"服务端异常"，
     * 而真实情况多半是接口地址写错了。打 404 才能让人第一时间去看 URL。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result<Void> handleNoResource(NoResourceFoundException ex) {
        return Result.fail(HttpStatus.NOT_FOUND.value(), "接口不存在");
    }

    /**
     * 方法不对（对只读端点发了 POST 之类）：405。同样是为了让联调的人一眼看出是动词用错，
     * 而不是去猜服务端为什么炸了。
     */
    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    @ResponseStatus(HttpStatus.METHOD_NOT_ALLOWED)
    public Result<Void> handleWrongMethod(Exception ex) {
        return Result.fail(HttpStatus.METHOD_NOT_ALLOWED.value(), "请求方法不支持");
    }

    /**
     * 请求体不是合法 JSON（或字段类型对不上）：400。缺参、参数类型不对同样归到这里，
     * 都是调用方的锅，不该惊动"服务端异常"。
     */
    @ExceptionHandler({
        HttpMessageNotReadableException.class,
        MissingServletRequestParameterException.class,
        MethodArgumentTypeMismatchException.class,
    })
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> handleBadRequest(Exception ex) {
        return Result.fail(HttpStatus.BAD_REQUEST.value(), "请求参数不合法");
    }

    /**
     * 对象存储侧的错误。AWS 的错误码只进日志：它是给运维定位用的，不是给用户的第二份事实。
     */
    @ExceptionHandler(AwsServiceException.class)
    @ResponseStatus(HttpStatus.BAD_GATEWAY)
    public Result<Void> handleStorage(AwsServiceException ex) {
        log.error("对象存储调用失败: awsErrorCode={}", ex.awsErrorDetails().errorCode(), ex);
        return Result.fail(HttpStatus.BAD_GATEWAY.value(), "存储服务暂不可用");
    }

    /**
     * 兜底：不打堆栈就查不到根因，但堆栈绝不进响应体。
     *
     * <p>这一行 ERROR 就是上报动作：{@code @RestControllerAdvice} 先于 Sentry 的异常解析器
     * 处理掉异常，事件只能由 sentry-logback 桥从这里发出去，不要改成 WARN 或去掉 throwable。
     */
    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public Result<Void> handleUnexpected(Exception ex) {
        log.error("未预期的服务端异常", ex);
        return Result.fail(HttpStatus.INTERNAL_SERVER_ERROR.value(), "服务端异常，请稍后重试");
    }
}
