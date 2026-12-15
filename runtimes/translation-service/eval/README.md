# Translation quality gate

`corpus.example.jsonl` 是业务语料导入模板，不是验收语料。

每个方向至少准备 100–300 条真实业务句，字段：

```text
id, sourceLang, targetLang, mode, source, reference, risk
```

验收要求：

- 数字、否定、占位符、专名不丢失；
- 术语表命中；
- 人工可接受率达到业务阈值；
- `commercial=false` 的模型在许可证门禁开启时不得进入生产；
- Fast/Standard/High 分别验收，不能用 High 的结果代替 Fast。

建议把真实语料放在部署侧私有目录，不提交仓库；通过
`TRANSLATION_EVAL_CORPUS` 指向语料文件。
