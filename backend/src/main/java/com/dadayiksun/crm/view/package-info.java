/**
 * 조립 자리 [제안, #142] (API 설계 4-1). 여러 도메인을 합치는 화면 응답을 만든다.
 * 모든 업무 패키지보다 위층이라 각 도메인의 Reader를 읽는다. 쓰기는 각 도메인 Service에 맡기고 view는 트랜잭션을 열지 않는다. 업무 패키지는 이 패키지를 import하지 않는다.
 */
package com.dadayiksun.crm.view;
