package com.northstar.it.analytics.vo;

import com.northstar.it.ticket.vo.TicketListItemVO;
import java.util.List;

/**
 * 工作台摘要：无权限的字段返回 null，前端不自行推断权限。
 */
public class DashboardSummaryVO {

    private final Long myOpenTickets;
    private final Long myPendingConfirm;
    private final Long poolTickets;
    private final Long assignedToMe;
    private final Long slaAtRisk;
    private final List<TicketListItemVO> recentTickets;
    private final AnalyticsOverviewVO global;

    public DashboardSummaryVO(Long myOpenTickets, Long myPendingConfirm, Long poolTickets, Long assignedToMe,
            Long slaAtRisk, List<TicketListItemVO> recentTickets, AnalyticsOverviewVO global) {
        this.myOpenTickets = myOpenTickets;
        this.myPendingConfirm = myPendingConfirm;
        this.poolTickets = poolTickets;
        this.assignedToMe = assignedToMe;
        this.slaAtRisk = slaAtRisk;
        this.recentTickets = recentTickets;
        this.global = global;
    }

    public Long getMyOpenTickets() {
        return myOpenTickets;
    }

    public Long getMyPendingConfirm() {
        return myPendingConfirm;
    }

    public Long getPoolTickets() {
        return poolTickets;
    }

    public Long getAssignedToMe() {
        return assignedToMe;
    }

    public Long getSlaAtRisk() {
        return slaAtRisk;
    }

    public List<TicketListItemVO> getRecentTickets() {
        return recentTickets;
    }

    public AnalyticsOverviewVO getGlobal() {
        return global;
    }
}
