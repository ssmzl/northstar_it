"""IT 对话图：intent →（条件边）→ ticket_context / retrieve → answer → finalize。

降级路径：ticket_context 或 retrieve 节点失败时仍进入 answer，
最终状态保持 SUCCESS 且 degraded=true；整体超时由 runner 置 TIMEOUT。
"""

from langgraph.graph import END, START, StateGraph

from app.graph.nodes import (
    NODE_ANSWER,
    NODE_FINALIZE,
    NODE_INTENT,
    NODE_RETRIEVE,
    NODE_TICKET_CONTEXT,
    ChatGraphNodes,
)
from app.graph.state import ChatState

ROUTE_ANSWER = NODE_ANSWER
ROUTE_TICKET_CONTEXT = NODE_TICKET_CONTEXT
ROUTE_RETRIEVE = NODE_RETRIEVE


def route_after_intent(state: ChatState) -> str:
    """条件边：寒暄直接回答；带工单上下文的求助先取工单；其余走知识检索。"""
    if state.get("intent") == "SMALLTALK":
        return ROUTE_ANSWER
    if state.get("intent") == "TICKET_ASSIST" and state.get("ticket_id"):
        return ROUTE_TICKET_CONTEXT
    return ROUTE_RETRIEVE


def build_chat_graph(nodes: ChatGraphNodes):
    graph = StateGraph(ChatState)
    graph.add_node(NODE_INTENT, nodes.intent)
    graph.add_node(NODE_TICKET_CONTEXT, nodes.ticket_context)
    graph.add_node(NODE_RETRIEVE, nodes.retrieve)
    graph.add_node(NODE_ANSWER, nodes.answer)
    graph.add_node(NODE_FINALIZE, nodes.finalize)

    graph.add_edge(START, NODE_INTENT)
    graph.add_conditional_edges(
        NODE_INTENT,
        route_after_intent,
        {
            ROUTE_ANSWER: NODE_ANSWER,
            ROUTE_TICKET_CONTEXT: NODE_TICKET_CONTEXT,
            ROUTE_RETRIEVE: NODE_RETRIEVE,
        },
    )
    graph.add_edge(NODE_TICKET_CONTEXT, NODE_RETRIEVE)
    graph.add_edge(NODE_RETRIEVE, NODE_ANSWER)
    graph.add_edge(NODE_ANSWER, NODE_FINALIZE)
    graph.add_edge(NODE_FINALIZE, END)
    return graph.compile()
