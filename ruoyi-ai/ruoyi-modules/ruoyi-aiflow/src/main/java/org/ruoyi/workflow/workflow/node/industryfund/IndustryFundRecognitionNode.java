package org.ruoyi.workflow.workflow.node.industryfund;

import org.apache.commons.lang3.StringUtils;
import org.ruoyi.common.json.utils.JsonUtils;
import org.ruoyi.domain.vo.industryfund.IndustryFundRecognitionTaskVo;
import org.ruoyi.service.industryfund.IndustryFundRecognitionService;
import org.ruoyi.workflow.entity.WorkflowComponent;
import org.ruoyi.workflow.entity.WorkflowNode;
import org.ruoyi.workflow.util.SpringUtil;
import org.ruoyi.workflow.workflow.NodeProcessResult;
import org.ruoyi.workflow.workflow.WfNodeState;
import org.ruoyi.workflow.workflow.WfState;
import org.ruoyi.workflow.workflow.data.NodeIOData;
import org.ruoyi.workflow.workflow.node.AbstractWfNode;

import java.util.List;
import java.util.Map;

import static org.ruoyi.workflow.cosntant.AdiConstant.WorkflowConstant.DEFAULT_OUTPUT_PARAM_NAME;

public class IndustryFundRecognitionNode extends AbstractWfNode {
    public IndustryFundRecognitionNode(WorkflowComponent component, WorkflowNode node, WfState state, WfNodeState nodeState) {
        super(component, node, state, nodeState);
    }

    @Override
    public NodeProcessResult onProcess() {
        IndustryFundRecognitionNodeConfig config = checkAndGetConfig(IndustryFundRecognitionNodeConfig.class);
        String input = getFirstInputText();
        if (StringUtils.isBlank(input)) throw new IllegalArgumentException("产业基金智能填单节点需要草稿ID");
        Long draftId;
        try { draftId = Long.valueOf(input.trim()); }
        catch (Exception e) { throw new IllegalArgumentException("草稿ID格式错误: " + input); }
        IndustryFundRecognitionService service = SpringUtil.getBean(IndustryFundRecognitionService.class);
        Long taskId = service.start(draftId);
        long deadline = System.currentTimeMillis() + config.getTimeoutSeconds() * 1000L;
        IndustryFundRecognitionTaskVo task;
        while (true) {
            task = service.getTask(taskId);
            if (List.of("COMPLETED", "FAILED", "CANCELLED").contains(task.getStatus())) break;
            if (System.currentTimeMillis() >= deadline) { service.cancel(taskId); throw new RuntimeException("产业基金识别任务超时"); }
            try { Thread.sleep(1000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); service.cancel(taskId); throw new RuntimeException("任务被中断", e); }
        }
        if (!"COMPLETED".equals(task.getStatus())) throw new RuntimeException("产业基金识别失败: " + task.getErrorMessage());
        String output = JsonUtils.toJsonString(Map.of("task", task, "suggestions", service.suggestions(taskId)));
        return NodeProcessResult.builder().content(List.of(NodeIOData.createByText(DEFAULT_OUTPUT_PARAM_NAME, "", output))).build();
    }
}
