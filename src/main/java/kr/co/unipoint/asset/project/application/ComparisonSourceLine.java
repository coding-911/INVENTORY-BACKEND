package kr.co.unipoint.asset.project.application;

import kr.co.unipoint.asset.project.application.PurchaseSalesComparisonView.ComparisonLine;
import kr.co.unipoint.asset.project.application.Refs.ProductRef;

/** 매입·매출 비교에 넣을 품목 하나와 그 제품. 매입 쪽인지는 {@code line.document().tradeType()}으로 본다. */
public record ComparisonSourceLine(ProductRef product, ComparisonLine line) {}
