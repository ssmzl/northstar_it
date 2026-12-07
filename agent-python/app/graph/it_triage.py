"""IT 工单分诊图：triage_intent → retrieve → classify → finalize。

检索只用于给出参考知识，模型或检索失败都回退规则建议并标记 degraded。
"""

from langgraph.graph import END, START, StateGraph

from app.graph.nodes import (
    NODE_CLASSIFY,
    NODE_FINALIZE,
    NODE_INTENT,
    NODE_RETRIEVE,
    TriageGraphNodes,
)
from app.graph.state import TriageState


def build_triage_graph(nodes: TriageGraphNodes):
    graph = StateGraph(TriageState)
    graph.add_node(NODE_INTENT, nodes.triage_intent)
    graph.add_node(NODE_RETRIEVE, nodes.retrieve)
    graph.add_node(NODE_CLASSIFY, nodes.classify)
    graph.add_node(NODE_FINALIZE, nodes.finalize)

    graph.add_edge(START, NODE_INTENT)
    graph.add_edge(NODE_INTENT, NODE_RETRIEVE)
    graph.add_edge(NODE_RETRIEVE, NODE_CLASSIFY)
    graph.add_edge(NODE_CLASSIFY, NODE_FINALIZE)
    graph.add_edge(NODE_FINALIZE, END)
    return graph.compile()
