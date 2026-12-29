package com.example.mcpbridge.handlers;

import com.nomagic.magicdraw.core.Project;
import com.nomagic.magicdraw.openapi.uml.ModelElementsManager;
import com.nomagic.magicdraw.openapi.uml.SessionManager;
import com.nomagic.uml2.MagicDrawProfile;
import com.nomagic.uml2.ext.jmi.helpers.StereotypesHelper;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Constraint;
import com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Element;
import com.nomagic.uml2.impl.ElementsFactory;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.util.StringJoiner;
import org.json.simple.JSONArray;
import org.json.simple.JSONObject;
import org.json.simple.parser.JSONParser;

/**
 * POST /project/{id}/legend
 *   Body: {"ownerId": str, "name": str, "items": [{"name": str, "color": "#RRGGBB"}]}
 *   Creates a Legend (Class + «Legend») with items (Constraint + «LegendItem», adornment = fill color).
 *   Response 201: {"id": str, "name": str, "items": [{"id": str, "name": str, "color": str}]}
 *
 * Structure verified against openapi example "Legend Item Implementation Sample.mdzip".
 * ponytail: fill color only; item conditions (auto-apply) are stage 2.
 */
public class LegendHandler extends BaseHandler {

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        sendError(exchange, 400, "Use ProjectDispatcherHandler: /project/{id}/legend");
    }

    public void handleCreate(HttpExchange exchange, Project project) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) { sendError(exchange, 405, "Method Not Allowed"); return; }
        JSONObject json;
        try { json = (JSONObject) new JSONParser().parse(readRequestBody(exchange)); }
        catch (Exception e) { sendError(exchange, 400, "Invalid JSON: " + e.getMessage()); return; }

        String ownerId = (String) json.get("ownerId");
        String name = json.get("name") != null ? json.get("name").toString() : "Legend";
        Object itemsRaw = json.get("items");
        if (ownerId == null) { sendError(exchange, 400, "ownerId is required."); return; }
        if (!(itemsRaw instanceof JSONArray) || ((JSONArray) itemsRaw).isEmpty()) {
            sendError(exchange, 400, "items is required (non-empty list)."); return;
        }
        Element owner = resolveElement(project, ownerId);
        if (owner == null) { sendError(exchange, 404, "Owner not found: " + ownerId); return; }

        // Validate colors before opening a session
        JSONArray items = (JSONArray) itemsRaw;
        int[] rgb = new int[items.size()];
        for (int i = 0; i < items.size(); i++) {
            Object c = ((JSONObject) items.get(i)).get("color");
            try { rgb[i] = java.awt.Color.decode(c == null ? "#FFFFFF" : c.toString().trim()).getRGB(); }
            catch (NumberFormatException e) { sendError(exchange, 400, "Invalid color (use #RRGGBB): " + c); return; }
        }

        SessionManager sm = SessionManager.getInstance();
        sm.createSession(project, "MCP: create legend - " + name);
        try {
            ElementsFactory f = project.getElementsFactory();
            MagicDrawProfile md = MagicDrawProfile.getInstance(owner);

            com.nomagic.uml2.ext.magicdraw.classes.mdkernel.Class legend = f.createClassInstance();
            legend.setName(name);
            ModelElementsManager.getInstance().addElement(legend, owner);
            StereotypesHelper.addStereotype(legend, md.getLegend());

            StringJoiner out = new StringJoiner(",", "[", "]");
            for (int i = 0; i < items.size(); i++) {
                JSONObject it = (JSONObject) items.get(i);
                String itemName = it.get("name") != null ? it.get("name").toString() : "Item " + (i + 1);
                Constraint c = f.createConstraintInstance();
                c.setName(itemName);
                c.setSpecification(f.createOpaqueExpressionInstance());
                legend.getOwnedRule().add(c);
                StereotypesHelper.addStereotype(c, md.getLegendItem());
                // Color is a signed HEX int, e.g. #FFCC00 -> ARGB 0xFFFFCC00 -> "-3400"
                // (verified in 2026x samples/product features/legends.mdzip: fillColor="-6667")
                md.legendItem().setAdornment(c,
                    "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<adornment fillColor=\"" + Integer.toString(rgb[i], 16) + "\" transparency=\"0\" lineWidth=\"0\" representAsPath=\"false\"/>");
                out.add("{\"id\":\"" + escapeJson(c.getLocalID()) + "\",\"name\":\"" + escapeJson(itemName)
                    + "\",\"color\":\"" + String.format("#%06X", rgb[i] & 0xFFFFFF) + "\"}");
            }
            sm.closeSession(project);
            revealInContainmentTree(project, legend);
            sendJson(exchange, 201, "{\"id\":\"" + escapeJson(legend.getLocalID()) + "\",\"name\":\""
                + escapeJson(name) + "\",\"items\":" + out + "}");
        } catch (Exception e) {
            try { sm.cancelSession(project); } catch (Exception ignore) {}
            e.printStackTrace(System.err);
            sendError(exchange, 500, "Failed to create legend: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }
}
