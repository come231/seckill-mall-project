"""智能客服(Python / FastAPI / LangChain)应用包。

与 Java 版 `ai-customer-service/` 通过同一套 MySQL 表、同一个 Chroma 库、同一份
prompt/skills/faq 静态资源协作;两者监听同一个 8900 端口,因此**不同时启动**。

见 app/config.py 顶部的说明。
"""
