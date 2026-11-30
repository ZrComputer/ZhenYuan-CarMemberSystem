package cn.zhenyuan.carmember;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * 提供后台管理站点的统一入口。
 *
 * <p>后台页面作为静态资源发布。本控制器只负责把根路径和几个兼容入口重定向
 * 到完整工作台，不处理登录状态或业务请求；后台 API 的身份校验由安全过滤器
 * 和具体接口完成。</p>
 */
@Controller
class AdminSite {

    /**
     * 将站点根路径及后台目录入口重定向到模块化管理工作台。
     *
     * @return Spring MVC 重定向视图名称
     */
    @GetMapping({"/", "/admin", "/admin/"})
    String home() {
        return "redirect:/admin/modules/index.html";
    }
}
