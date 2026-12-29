package com.example.mcpbridge.handlers;

import com.nomagic.magicdraw.core.Project;
import com.nomagic.magicdraw.openapi.uml.ModelElementsManager;
import com.nomagic.uml2.ext.magicdraw.actions.mdbasicactions.CallBehaviorAction;
import com.nomagic.uml2.ext.magicdraw.actions.mdbasicactions.InputPin;
import com.nomagic.uml2.ext.magicdraw.actions.mdbasicactions.OutputPin;
import com.nomagic.uml2.ext.magicdraw.actions.mdbasicactions.SendSignalAction;
import com.nomagic.uml2.ext.magicdraw.actions.mdcompleteactions.AcceptEventAction;
import com.nomagic.uml2.ext.magicdraw.actions.mdintermediateactions.BroadcastSignalAction;
import com.nomagic.uml2.ext.magicdraw.activities.mdbasicactivities.ActivityEdge;
import com.nomagic.uml2.ext.magicdraw.activities.mdbasicactivities.ActivityParameterNode;
import com.nomagic.uml2.ext.magicdraw.activities.mdfundamentalactivities.Activity;
import com.nomagic.uml2.ext.magicdraw.activities.mdfundamentalactivities.ActivityNode;
import com.nomagic.uml2.ext.magicdraw.activities.mdintermediateactivities.ActivityPartition;
import com.nomagic.uml2.ext.magicdraw.activities.mdintermediateactivities.DecisionNode;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.LiteralInteger;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.LiteralUnlimitedNatural;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.OpaqueExpression;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Parameter;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.ParameterDirectionKind;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.ParameterDirectionKindEnum;
import com.nomagic.uml2.ext.magicdraw.commonbehaviors.mdbasicbehaviors.Behavior;
import com.nomagic.uml2.ext.magicdraw.commonbehaviors.mdcommunications.Signal;
import com.nomagic.uml2.ext.magicdraw.commonbehaviors.mdcommunications.SignalEvent;
import com.nomagic.uml2.ext.magicdraw.commonbehaviors.mdcommunications.Trigger;
import com.nomagic.uml2.impl.ElementsFactory;import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Comment;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Element;
import com.nomagic.magicdraw.uml.BaseElement;
import com.nomagic.uml2.ext.jmi.helpers.CoreHelper;
import com.nomagic.uml2.ext.jmi.helpers.StereotypesHelper;
import com.nomagic.uml2.ext.magicdraw.mdprofiles.Profile;
import com.nomagic.uml2.ext.magicdraw.mdprofiles.Stereotype;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.StringJoiner;

public abstract class BaseHandler implements HttpHandler {

    protected void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.getResponseHeaders().set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(statusCode, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    protected void sendError(HttpExchange exchange, int statusCode, String message) throws IOException {
        sendJson(exchange, statusCode, "{\"error\": \"" + escapeJson(message) + "\"}");
    }

    protected String readRequestBody(HttpExchange exchange) throws IOException {
        try (InputStream is = exchange.getRequestBody()) {
            return new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    protected String[] splitPath(HttpExchange exchange) {
        String path = exchange.getRequestURI().getPath();
        return path.replaceAll("^/+|/+$", "").split("/");
    }

    protected String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '\\': sb.append("\\\\"); break;
                case '"':  sb.append("\\\""); break;
                case '\n': sb.append("\\n");  break;
                case '\r': sb.append("\\r");  break;
                case '\t': sb.append("\\t");  break;
                case '\b': sb.append("\\b");  break;
                case '\f': sb.append("\\f");  break;
                default:
                    // 나머지 제어문자(U+0000~U+001F)를 그대로 흘리면 깨진 JSON이 나가
                    // 클라이언트 파서가 죽는다. 이 코드베이스는 문자열 연결로 JSON을
                    // 만들기 때문에 여기가 단일 실패점이다.
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }

    // ── 공통 헬퍼 ────────────────────────────────────────────────────────────

    /**
     * MagicDraw 태그값 조회 API의 반환값을 문자열로 만든다. 여러 값이면 ", "로 잇는다
     * (set_stereotype_property 의 쉼표 구분 입력과 같은 형식).
     *
     * getStereotypePropertyValueAsString / getStereotypePropertyValue 는
     * 값이 하나여도 List 를 돌려준다. 그대로 toString() 하면 "[REQ-001]" 처럼
     * 대괄호가 붙고, 비었을 때 "" 대신 "[]" 가 나간다.
     */
    protected String valuesOf(Object raw) {
        if (raw == null) return "";
        if (raw instanceof java.util.Collection) {
            StringJoiner sj = new StringJoiner(", ");
            for (Object v : (java.util.Collection<?>) raw) {
                if (v != null) sj.add(v.toString());
            }
            return sj.toString();
        }
        return raw.toString();
    }

    /** BaseElement → Element 캐스팅 헬퍼 (2026x: getElementByID returns BaseElement) */
    protected Element resolveElement(Project project, String id) {
        BaseElement base = project.getElementByID(id);
        return (base instanceof Element) ? (Element) base : null;
    }

    /**
     * Containment Tree(좌측 모델 탐색기)에서 해당 요소까지 경로를 펼치고 선택·스크롤한다.
     * 새 요소/다이어그램 생성 직후 호출하면 트리에서 바로 보인다.
     * UI 작업이므로 EDT(Swing 이벤트 스레드)에서 비동기 실행하여 HTTP 응답을 막지 않는다.
     * 모든 예외는 무시한다(시각화 실패가 생성 자체를 실패시키면 안 됨).
     *
     * Tree.openNode(BaseElement, select, appendSelection, requestFocus, scrollToVisible)
     */
    protected void revealInContainmentTree(Project project, Element el) {
        if (project == null || el == null) return;
        try {
            Object browser = project.getClass().getMethod("getBrowser").invoke(project);
            if (browser == null) return;
            Object tree = browser.getClass().getMethod("getContainmentTree").invoke(browser);
            if (tree == null) return;
            Class<?> baseElClass = Class.forName("com.nomagic.magicdraw.uml.BaseElement");
            final Method openNode = tree.getClass().getMethod("openNode",
                baseElClass, boolean.class, boolean.class, boolean.class, boolean.class);
            final Object fTree = tree;
            javax.swing.SwingUtilities.invokeLater(() -> {
                // select=true, appendSelection=false, requestFocus=false, scrollToVisible=true
                try { openNode.invoke(fTree, el, true, false, false, true); } catch (Exception ignore) {}
            });
        } catch (Exception ignore) {}
    }

    /**
     * 스테레오타입을 적용하고 실제로 붙은 것을 "프로파일::이름"으로 돌려준다.
     * "TestProfile::Subsystem"처럼 프로파일을 지정하면 그 프로파일에서만 찾는다
     * (같은 이름이 여러 프로파일에 있을 때 엉뚱한 것이 붙는 것을 막음).
     * 적용되지 않았으면 예외를 던진다 — 예전처럼 조용히 넘어가지 않는다.
     */
    protected String applyStereotype(Project project, Element el, String stereotypeName) {
        if (stereotypeName.contains("::")) {
            Stereotype st = findQualifiedStereotype(project, stereotypeName);
            if (st == null) throw new IllegalArgumentException("스테레오타입을 찾을 수 없습니다: " + stereotypeName);
            StereotypesHelper.addStereotype(el, st);
            return stereotypeLabel(st);
        }
        applyStereotypeByName(project, el, stereotypeName);
        for (Stereotype st : StereotypesHelper.getStereotypes(el)) {
            if (stereotypeName.equalsIgnoreCase(st.getName())) return stereotypeLabel(st);
        }
        throw new IllegalStateException("스테레오타입 적용 실패: " + stereotypeName);
    }

    /** 글자 값을 타입에 맞게 변환: 열거형 → 리터럴(이름으로 찾음), Integer/Real/Boolean → 숫자/참거짓, 그 외 → 그대로. */
    protected Object convertForType(com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Type t, String s) throws Exception {
        if (t instanceof com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Enumeration) {
            for (com.nomagic.uml2.ext.magicdraw.classes.mdkernel.EnumerationLiteral lit
                    : ((com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Enumeration) t).getOwnedLiteral())
                if (s.equals(lit.getName())) return lit;
            throw new Exception("열거형 " + t.getName() + "에 리터럴이 없습니다: " + s);
        }
        String tn = t != null ? String.valueOf(t.getName()) : "";
        try {
            switch (tn) {
                case "Integer": return Integer.valueOf(s.trim());
                case "Real":    return Double.valueOf(s.trim());
                case "Boolean": return Boolean.valueOf(s.trim());
                default:        return s;
            }
        } catch (NumberFormatException e) {
            throw new Exception(tn + " 타입에 맞지 않는 값입니다: " + s);
        }
    }

    /** "Profile::Stereotype" → 그 프로파일의 스테레오타입. 없으면 null. */
    protected Stereotype findQualifiedStereotype(Project project, String qualified) {
        int i = qualified.lastIndexOf("::");
        Profile p = StereotypesHelper.getProfile(project, qualified.substring(0, i).trim());
        return p == null ? null : StereotypesHelper.getStereotype(project, qualified.substring(i + 2).trim(), p);
    }

    protected String stereotypeLabel(Stereotype st) {
        Profile p = st.getProfile();
        return (p != null ? p.getName() + "::" : "") + st.getName();
    }

    /**
     * 이름만으로 적용. StereotypesHelper API를 4단계 순서로 시도한다.
     *   1) addStereotypeByString(Element, String)
     *   2) addStereotypeByString(Element, String, profileName) — SysML/UML Standard Profile
     *   3) getStereotype(Project, String) + addStereotype(Element, Stereotype)
     *   4) getStereotype(Project, String, profileName) + addStereotype
     */
    private void applyStereotypeByName(Project project, Element el, String stereotypeName) {
        try {
            Class<?> shClass = Class.forName("com.nomagic.uml2.ext.jmi.helpers.StereotypesHelper");
            Class<?> stClass = Class.forName("com.nomagic.uml2.ext.magicdraw.mdprofiles.Stereotype");
            StringBuilder log = new StringBuilder();
            String[] profiles = {"SysML", "UML Standard Profile", "StandardProfile"};

            // 1) addStereotypeByString(Element, String)
            try {
                Method m = shClass.getMethod("addStereotypeByString", Element.class, String.class);
                m.invoke(null, el, stereotypeName);
                System.err.println("[Stereotype] OK via addStereotypeByString(E, \"" + stereotypeName + "\")");
                return;
            } catch (NoSuchMethodException e) {
                log.append("addStereotypeByString(E,S) not found; ");
            } catch (java.lang.reflect.InvocationTargetException e) {
                log.append("addStereotypeByString(E,S) threw: ").append(e.getCause()).append("; ");
            }

            // 2) addStereotypeByString(Element, String, profileName)
            for (String profile : profiles) {
                try {
                    Method m = shClass.getMethod("addStereotypeByString", Element.class, String.class, String.class);
                    m.invoke(null, el, stereotypeName, profile);
                    System.err.println("[Stereotype] OK via addStereotypeByString(E, \"" + stereotypeName + "\", \"" + profile + "\")");
                    return;
                } catch (NoSuchMethodException e) { log.append("addStereotypeByString(E,S,S) not found; "); break; }
                  catch (java.lang.reflect.InvocationTargetException e) {
                    log.append("addStereotypeByString(\"").append(profile).append("\") threw: ").append(e.getCause()).append("; ");
                }
            }

            // 3) getStereotype(Project, String) + addStereotype(Element, Stereotype)
            try {
                Method getS = shClass.getMethod("getStereotype", Project.class, String.class);
                Object st = getS.invoke(null, project, stereotypeName);
                if (st != null) {
                    shClass.getMethod("addStereotype", Element.class, stClass).invoke(null, el, st);
                    System.err.println("[Stereotype] OK via getStereotype+addStereotype for \"" + stereotypeName + "\"");
                    return;
                }
                log.append("getStereotype returned null; ");
            } catch (NoSuchMethodException e) {
                log.append("addStereotype(E,St) not found; ");
            } catch (java.lang.reflect.InvocationTargetException e) {
                log.append("addStereotype threw: ").append(e.getCause()).append("; ");
            }

            // 4) getStereotype(Project, String, profileName) + addStereotype
            for (String profile : profiles) {
                try {
                    Method getS = shClass.getMethod("getStereotype", Project.class, String.class, String.class);
                    Object st = getS.invoke(null, project, stereotypeName, profile);
                    if (st != null) {
                        shClass.getMethod("addStereotype", Element.class, stClass).invoke(null, el, st);
                        System.err.println("[Stereotype] OK via getStereotype(P,S,\"" + profile + "\")+addStereotype");
                        return;
                    }
                } catch (NoSuchMethodException e) { break; }
                  catch (java.lang.reflect.InvocationTargetException ignore) {}
            }

            System.err.println("[Stereotype] FAILED for \"" + stereotypeName + "\": " + log);
        } catch (ClassNotFoundException e) {
            System.err.println("[Stereotype] StereotypesHelper class not found: " + e.getMessage());
        } catch (Exception e) {
            System.err.println("[Stereotype] Unexpected error: " + e.getMessage());
        }
    }

    /**
     * 관계 요소에서 source/target 요소 ID를 추출.
     * - Dependency 계열 (Dependency, Usage, Realization, Abstraction, Satisfy, Verify …):
     *     client[0] → sourceId,  supplier[0] → targetId
     * - Generalization:
     *     specific → sourceId,  general → targetId
     * - Connector:
     *     end[0].role → sourceId,  end[1].role → targetId
     * 해당 메서드가 없거나 값이 없으면 빈 문자열.
     * @return String[2] — {sourceId, targetId}
     */
    protected String[] getRelationEndpointIds(Element el) {
        String sourceId = "", targetId = "";

        // Dependency 계열: getClient() / getSupplier()
        try {
            Object clients = el.getClass().getMethod("getClient").invoke(el);
            if (clients instanceof java.util.Collection) {
                for (Object c : (java.util.Collection<?>) clients) {
                    if (c instanceof Element) { sourceId = ((Element) c).getLocalID(); break; }
                }
            }
        } catch (Exception ignore) {}
        try {
            Object suppliers = el.getClass().getMethod("getSupplier").invoke(el);
            if (suppliers instanceof java.util.Collection) {
                for (Object s : (java.util.Collection<?>) suppliers) {
                    if (s instanceof Element) { targetId = ((Element) s).getLocalID(); break; }
                }
            }
        } catch (Exception ignore) {}

        // Generalization: getSpecific() / getGeneral()
        if (sourceId.isEmpty()) {
            try {
                Object specific = el.getClass().getMethod("getSpecific").invoke(el);
                if (specific instanceof Element) sourceId = ((Element) specific).getLocalID();
            } catch (Exception ignore) {}
        }
        if (targetId.isEmpty()) {
            try {
                Object general = el.getClass().getMethod("getGeneral").invoke(el);
                if (general instanceof Element) targetId = ((Element) general).getLocalID();
            } catch (Exception ignore) {}
        }

        // ActivityEdge (ControlFlow/ObjectFlow): getSource() / getTarget() return a single node
        if (sourceId.isEmpty()) {
            try {
                Object s = el.getClass().getMethod("getSource").invoke(el);
                Object t = el.getClass().getMethod("getTarget").invoke(el);
                if (s instanceof Element) sourceId = ((Element) s).getLocalID();
                if (t instanceof Element) targetId = ((Element) t).getLocalID();
            } catch (Exception ignore) {}
        }

        // Connector: getEnd() → List<ConnectorEnd>, each has getRole()
        if (sourceId.isEmpty()) {
            try {
                Object ends = el.getClass().getMethod("getEnd").invoke(el);
                if (ends instanceof java.util.List) {
                    java.util.List<?> endList = (java.util.List<?>) ends;
                    if (endList.size() >= 1) {
                        Object role = endList.get(0).getClass().getMethod("getRole").invoke(endList.get(0));
                        if (role instanceof Element) sourceId = ((Element) role).getLocalID();
                    }
                    if (endList.size() >= 2) {
                        Object role = endList.get(1).getClass().getMethod("getRole").invoke(endList.get(1));
                        if (role instanceof Element) targetId = ((Element) role).getLocalID();
                    }
                }
            } catch (Exception ignore) {}
        }

        // Association etc.: ends are typed properties, CoreHelper resolves them
        if (sourceId.isEmpty() && el instanceof com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Relationship) {
            try {
                Element s = CoreHelper.getClientElement(el);
                Element t = CoreHelper.getSupplierElement(el);
                if (s != null) sourceId = s.getLocalID();
                if (t != null) targetId = t.getLocalID();
            } catch (Exception ignore) {}
        }

        return new String[]{sourceId, targetId};
    }

    /**
     * Element의 documentation 반환 (ownedComment.body).
     * Comment가 없으면 빈 문자열.
     */
    protected String readDocumentation(Element el) {
        java.util.Collection<Comment> comments = el.getOwnedComment();
        if (comments != null && !comments.isEmpty()) {
            String body = comments.iterator().next().getBody();
            return body != null ? body : "";
        }
        return "";
    }

    /**
     * 요소에 적용된 모든 스테레오타입과 그 속성값(tagged value)을 JSON 배열로 반환.
     * 반환 형식: [{"name":"StName","properties":[{"name":"propName","value":"val"}, ...]}, ...]
     * 실패 시 빈 배열 "[]" 반환.
     */
    protected String readStereotypePropertiesJson(Project project, Element el) {
        try {
            Class<?> shClass = Class.forName("com.nomagic.uml2.ext.jmi.helpers.StereotypesHelper");
            Method getStereotypes = shClass.getMethod("getStereotypes", Element.class);
            List<?> stereotypes = (List<?>) getStereotypes.invoke(null, el);

            StringJoiner stereoArray = new StringJoiner(",", "[", "]");
            for (Object st : stereotypes) {
                if (st == null) continue;
                String stName = "";
                try {
                    Object nameObj = st.getClass().getMethod("getName").invoke(st);
                    if (nameObj != null) stName = nameObj.toString();
                } catch (Exception e) {
                    stName = st.toString();
                }

                StringJoiner propsArray = new StringJoiner(",", "[", "]");
                try {
                    // 스테레오타입의 속성(태그) 목록.
                    // 2026x에서 getPropertiesFromStereotype 가 제거됨.
                    // 1순위: TagsHelper.getPropertiesWithDerived(Stereotype) — 상위 스테레오타입
                    //        (예: SysML «Requirement» ← «AbstractRequirement» 의 Id/Text)에서
                    //        상속·파생된 속성까지 포함해 반환한다.
                    // 2순위(폴백): 일반화(getGeneral) 계층을 직접 따라가며 owned attribute 수집.
                    Class<?> stClass = Class.forName("com.nomagic.uml2.ext.magicdraw.mdprofiles.Stereotype");
                    Class<?> thClass = Class.forName("com.nomagic.uml2.ext.jmi.helpers.TagsHelper");
                    java.util.List<Object> ownedAttrs = new java.util.ArrayList<>();
                    try {
                        Object pl = thClass.getMethod("getPropertiesWithDerived", stClass).invoke(null, st);
                        if (pl instanceof java.util.Collection)
                            for (Object a : (java.util.Collection<?>) pl) if (a != null) ownedAttrs.add(a);
                    } catch (Exception ignore) {}
                    if (ownedAttrs.isEmpty()) {
                        collectStereotypeAttributes(st, ownedAttrs,
                            java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>()));
                    }
                    {
                        for (Object prop : ownedAttrs) {
                            if (prop == null) continue;
                            String propName = "";
                            try {
                                Object pNameObj = prop.getClass().getMethod("getName").invoke(prop);
                                if (pNameObj != null) propName = pNameObj.toString();
                            } catch (Exception ignore) {}
                            // 확장 끝(base_Xxx)은 사용자 tagged value가 아니므로 제외
                            if (propName.isEmpty() || propName.startsWith("base_")) continue;

                            String propValue = "";
                            try {
                                // 현행 시그니처: getStereotypePropertyValueAsString(Element, Stereotype, String)
                                //   → 반환형은 List<String> 이다(javap로 2026.1.0 확인).
                                //   toString() 하면 "[REQ-001]" 처럼 대괄호가 붙고, 값이 없으면 "[]" 가 된다.
                                Method getVal = thClass.getMethod("getStereotypePropertyValueAsString",
                                    Element.class, stClass, String.class);
                                Object valObj = getVal.invoke(null, el, st, propName);
                                propValue = valuesOf(valObj);
                            } catch (Exception e) {
                                // fallback: getStereotypePropertyValue(Element, Stereotype, String) -> Object/List
                                try {
                                    Method getValRaw = thClass.getMethod("getStereotypePropertyValue",
                                        Element.class, stClass, String.class);
                                    Object raw = getValRaw.invoke(null, el, st, propName);
                                    propValue = valuesOf(raw);
                                } catch (Exception ignore) {}
                            }

                            propsArray.add(String.format("{\"name\":\"%s\",\"value\":\"%s\"}",
                                escapeJson(propName), escapeJson(propValue)));
                        }
                    }
                } catch (Exception ignore) {}

                stereoArray.add(String.format("{\"name\":\"%s\",\"properties\":%s}",
                    escapeJson(stName), propsArray));
            }
            return stereoArray.toString();
        } catch (Exception e) {
            System.err.println("[readStereotypeProps] failed: " + e.getMessage());
            return "[]";
        }
    }

    /**
     * 스테레오타입과 그 상위 스테레오타입(getGeneral)들이 정의한 모든 owned attribute를 수집한다.
     * SysML «Requirement»의 Id/Text 등은 상위 «AbstractRequirement»에서 상속되므로,
     * 본인의 owned attribute만 보면 누락된다 → 일반화 계층을 재귀적으로 따라 올라간다.
     * visited 는 순환(상호 일반화) 방지용 식별자 집합.
     */
    private void collectStereotypeAttributes(Object classifier, List<Object> out, java.util.Set<Object> visited) {
        if (classifier == null || !visited.add(classifier)) return;
        try {
            Object owned = classifier.getClass().getMethod("getOwnedAttribute").invoke(classifier);
            if (owned instanceof java.util.Collection) {
                for (Object a : (java.util.Collection<?>) owned) if (a != null) out.add(a);
            }
        } catch (Exception ignore) {}
        try {
            Object generals = classifier.getClass().getMethod("getGeneral").invoke(classifier);
            if (generals instanceof java.util.Collection) {
                for (Object g : (java.util.Collection<?>) generals)
                    collectStereotypeAttributes(g, out, visited);
            }
        } catch (Exception ignore) {}
    }

    // -- Activity diagram fields (element create/update + relation create) --

    private static String str(org.json.simple.JSONObject json, String key) {
        Object o = json.get(key);
        return o == null ? null : o.toString();
    }

    /**
     * guard/weight (edges), behaviorId (CallBehaviorAction, DecisionNode), signalId (send/accept actions),
     * parameterId/direction (ActivityParameterNode, Parameter), partitionIds (nodes), representsId (partitions).
     */
    protected void applyActivityProps(Project project, Element el, org.json.simple.JSONObject json) throws Exception {
        ElementsFactory f = project.getElementsFactory();

        String guard = str(json, "guard"), weight = str(json, "weight");
        if (guard != null || weight != null) {
            if (!(el instanceof ActivityEdge)) throw new Exception("guard/weight: ControlFlow/ObjectFlow only");
            ActivityEdge edge = (ActivityEdge) el;
            if (guard != null) {
                if (guard.isEmpty()) edge.setGuard(null);
                else {
                    OpaqueExpression oe = f.createOpaqueExpressionInstance();
                    oe.getBody().add(guard);
                    edge.setGuard(oe);
                }
            }
            if (weight != null) {
                if ("*".equals(weight.trim())) {
                    LiteralUnlimitedNatural w = f.createLiteralUnlimitedNaturalInstance();
                    w.setValue(-1); // -1 = unlimited (*)
                    edge.setWeight(w);
                } else {
                    LiteralInteger w = f.createLiteralIntegerInstance();
                    w.setValue(Integer.parseInt(weight.trim()));
                    edge.setWeight(w);
                }
            }
        }

        String behaviorId = str(json, "behaviorId");
        if (behaviorId != null) {
            Element b = resolveElement(project, behaviorId);
            if (!(b instanceof Behavior)) throw new Exception("behaviorId is not an Activity/Behavior: " + behaviorId);
            if (el instanceof CallBehaviorAction) {
                ((CallBehaviorAction) el).setBehavior((Behavior) b);
                syncPins(f, (CallBehaviorAction) el);
            } else if (el instanceof DecisionNode) {
                ((DecisionNode) el).setDecisionInput((Behavior) b);
            } else throw new Exception("behaviorId: CallBehaviorAction/DecisionNode only");
        }

        String signalId = str(json, "signalId");
        if (signalId != null) {
            Element s = resolveElement(project, signalId);
            if (!(s instanceof Signal)) throw new Exception("signalId is not a Signal: " + signalId);
            Signal sig = (Signal) s;
            if (el instanceof SendSignalAction) ((SendSignalAction) el).setSignal(sig);
            else if (el instanceof BroadcastSignalAction) ((BroadcastSignalAction) el).setSignal(sig);
            else if (el instanceof AcceptEventAction) {
                SignalEvent ev = f.createSignalEventInstance();
                ev.setName(sig.getName());
                ev.setSignal(sig);
                ModelElementsManager.getInstance().addElement(ev, nearestPackage(el));
                Trigger t = f.createTriggerInstance();
                t.setEvent(ev);
                ((AcceptEventAction) el).getTrigger().add(t);
            } else throw new Exception("signalId: SendSignalAction/BroadcastSignalAction/AcceptEventAction only");
        }

        String parameterId = str(json, "parameterId"), direction = str(json, "direction");
        if (el instanceof ActivityParameterNode) {
            ActivityParameterNode apn = (ActivityParameterNode) el;
            if (parameterId != null) {
                Element p = resolveElement(project, parameterId);
                if (!(p instanceof Parameter)) throw new Exception("parameterId is not a Parameter: " + parameterId);
                apn.setParameter((Parameter) p);
            } else if (apn.getParameter() == null && apn.getOwner() instanceof Activity) {
                // ponytail: auto-create the matching Activity parameter (same name/type) so one call is enough
                Parameter p = f.createParameterInstance();
                p.setName(apn.getName());
                p.setType(apn.getType());
                ((Activity) apn.getOwner()).getOwnedParameter().add(p);
                apn.setParameter(p);
            }
            if (direction != null && apn.getParameter() != null) apn.getParameter().setDirection(parseDirection(direction));
        } else if (el instanceof Parameter) {
            if (direction != null) ((Parameter) el).setDirection(parseDirection(direction));
        } else if (parameterId != null || direction != null) {
            throw new Exception("parameterId/direction: ActivityParameterNode/Parameter only");
        }

        Object partIds = json.get("partitionIds");
        if (partIds instanceof java.util.List) {
            if (!(el instanceof ActivityNode)) throw new Exception("partitionIds: actions/nodes only");
            for (Object id : (java.util.List<?>) partIds) {
                Element p = resolveElement(project, String.valueOf(id));
                if (!(p instanceof ActivityPartition)) throw new Exception("not an ActivityPartition: " + id);
                if (!((ActivityNode) el).getInPartition().contains(p)) ((ActivityNode) el).getInPartition().add((ActivityPartition) p);
            }
        }

        String representsId = str(json, "representsId");
        if (representsId != null) {
            if (!(el instanceof ActivityPartition)) throw new Exception("representsId: ActivityPartition only");
            Element r = resolveElement(project, representsId);
            if (r == null) throw new Exception("representsId element not found: " + representsId);
            ((ActivityPartition) el).setRepresents(r);
        }
    }

    private static ParameterDirectionKind parseDirection(String d) throws Exception {
        ParameterDirectionKind k = ParameterDirectionKindEnum.getByName(d.trim().toLowerCase());
        if (k == null) throw new Exception("direction must be in/out/inout/return: " + d);
        return k;
    }

    /** Create missing pins on a CallBehaviorAction from its behavior's parameters (matched by name). */
    private static void syncPins(ElementsFactory f, CallBehaviorAction a) {
        java.util.Set<String> have = new java.util.HashSet<>();
        for (InputPin p : a.getArgument()) have.add("in:" + p.getName());
        for (OutputPin p : a.getResult()) have.add("out:" + p.getName());
        for (Parameter par : a.getBehavior().getOwnedParameter()) {
            ParameterDirectionKind d = par.getDirection();
            boolean in  = d == ParameterDirectionKindEnum.IN  || d == ParameterDirectionKindEnum.INOUT;
            boolean out = d == ParameterDirectionKindEnum.OUT || d == ParameterDirectionKindEnum.INOUT
                       || d == ParameterDirectionKindEnum.RETURN;
            if (in && have.add("in:" + par.getName())) {
                InputPin p = f.createInputPinInstance();
                p.setName(par.getName()); p.setType(par.getType());
                a.getArgument().add(p);
            }
            if (out && have.add("out:" + par.getName())) {
                OutputPin p = f.createOutputPinInstance();
                p.setName(par.getName()); p.setType(par.getType());
                a.getResult().add(p);
            }
        }
    }

    private static Element nearestPackage(Element el) {
        Element e = el;
        while (e != null && !(e instanceof com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Package)) e = e.getOwner();
        return e;
    }
}
