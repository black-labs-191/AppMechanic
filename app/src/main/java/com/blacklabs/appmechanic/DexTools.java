package com.blacklabs.appmechanic;

import com.android.tools.smali.dexlib2.*;
import com.android.tools.smali.dexlib2.base.reference.BaseMethodReference;
import com.android.tools.smali.dexlib2.iface.*;
import com.android.tools.smali.dexlib2.iface.instruction.Instruction;
import com.android.tools.smali.dexlib2.immutable.*;
import com.android.tools.smali.dexlib2.immutable.instruction.*;
import com.android.tools.smali.dexlib2.writer.io.FileDataStore;
import com.android.tools.smali.dexlib2.writer.pool.DexPool;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Real DEX inspection and method return-value patching via dexlib2. */
final class DexTools {

  static JSONArray listMethods(File apk, String query, int limit) throws Exception {
    JSONArray out = new JSONArray();
    String q = query == null ? "" : query.toLowerCase(Locale.ROOT);
    try (ZipFile z = new ZipFile(apk)) {
      for (ZipEntry e : Collections.list(z.entries())) {
        if (!e.getName().matches("classes\\d*\\.dex")) continue;
        File tmp = File.createTempFile("dex", ".dex");
        try {
          try (InputStream in = z.getInputStream(e); OutputStream o = new FileOutputStream(tmp)) {
            MainActivity.copy(in, o, 256L << 20);
          }
          DexFile dex = DexFileFactory.loadDexFile(tmp, Opcodes.getDefault());
          for (ClassDef c : dex.getClasses()) {
            for (Method m : c.getMethods()) {
              String hay = (c.getType() + " " + m.getName()).toLowerCase(Locale.ROOT);
              if (!q.isEmpty() && !hay.contains(q)) continue;
              JSONObject o = new JSONObject();
              o.put("cls", c.getType());
              o.put("method", m.getName());
              o.put("ret", m.getReturnType());
              o.put("params", new JSONArray(m.getParameterTypes()));
              o.put("dex", e.getName());
              o.put("instructions", m.getImplementation() == null ? 0
                  : count(m.getImplementation().getInstructions()));
              out.put(o);
              if (out.length() >= limit) return out;
            }
          }
        } finally { tmp.delete(); }
      }
    }
    return out;
  }

  private static int count(Iterable<? extends Instruction> it) {
    int n = 0;
    for (Instruction ignored : it) n++;
    return n;
  }

  static String dumpMethod(File apk, String cls, String method) throws Exception {
    try (ZipFile z = new ZipFile(apk)) {
      for (ZipEntry e : Collections.list(z.entries())) {
        if (!e.getName().matches("classes\\d*\\.dex")) continue;
        File tmp = File.createTempFile("dex", ".dex");
        try {
          try (InputStream in = z.getInputStream(e); OutputStream o = new FileOutputStream(tmp)) {
            MainActivity.copy(in, o, 256L << 20);
          }
          DexFile dex = DexFileFactory.loadDexFile(tmp, Opcodes.getDefault());
          for (ClassDef c : dex.getClasses()) {
            if (!c.getType().equals(cls)) continue;
            for (Method m : c.getMethods()) {
              if (!m.getName().equals(method)) continue;
              StringBuilder s = new StringBuilder();
              s.append(c.getType()).append("->").append(m.getName())
               .append(m.getParameterTypes()).append(m.getReturnType()).append("\n");
              if (m.getImplementation() == null) s.append("(abstract/native - no body)\n");
              else for (Instruction ins : m.getImplementation().getInstructions())
                s.append("  ").append(ins.getOpcode().name).append('\n');
              return s.toString();
            }
          }
        } finally { tmp.delete(); }
      }
    }
    throw new IOException("Method not found: " + cls + "->" + method);
  }

  /**
   * Replace a method body with a constant return. Intended for debugging / feature-flag
   * experiments in apps you own. The caller shows a diff and requires authorization first.
   */
  static void patchReturn(ZipFile apkZip, Map<String, byte[]> replaced,
      String cls, String method, String ret, String value) throws Exception {
    for (ZipEntry e : Collections.list(apkZip.entries())) {
      if (!e.getName().matches("classes\\d*\\.dex")) continue;
      byte[] dexBytes = replaced.containsKey(e.getName())
          ? replaced.get(e.getName()) : ApkEngine.read(apkZip, e);
      File tmp = File.createTempFile("dex", ".dex");
      File outFile = File.createTempFile("dexout", ".dex");
      try {
        try (OutputStream o = new FileOutputStream(tmp)) { o.write(dexBytes); }
        DexFile dex = DexFileFactory.loadDexFile(tmp, Opcodes.getDefault());
        boolean found = false;
        DexPool pool = new DexPool(dex.getOpcodes());
        for (ClassDef c : dex.getClasses()) {
          if (!c.getType().equals(cls)) { pool.internClass(c); continue; }
          List<Method> methods = new ArrayList<>();
          for (Method m : c.getMethods()) {
            if (m.getName().equals(method) && m.getImplementation() != null) {
              methods.add(new ImmutableMethod(c.getType(), m.getName(), m.getParameters(),
                  m.getReturnType(), m.getAccessFlags(), m.getAnnotations(), m.getHiddenApiRestrictions(),
                  constantReturn(m.getReturnType(), value, m.getImplementation().getRegisterCount())));
              found = true;
            } else methods.add(m);
          }
          pool.internClass(new ImmutableClassDef(c.getType(), c.getAccessFlags(), c.getSuperclass(),
              c.getInterfaces(), c.getSourceFile(), c.getAnnotations(), c.getFields(), methods));
        }
        if (!found) continue;
        pool.writeTo(new FileDataStore(outFile));
        replaced.put(e.getName(), readAll(outFile));
        return;
      } finally { tmp.delete(); outFile.delete(); }
    }
    throw new IOException("Method with a body not found: " + cls + "->" + method);
  }

  private static MethodImplementation constantReturn(String ret, String value, int registers) throws IOException {
    List<Instruction> ins = new ArrayList<>();
    int regs = Math.max(1, registers);
    if (ret.equals("V")) {
      ins.add(new ImmutableInstruction10x(Opcode.RETURN_VOID));
    } else if (ret.equals("Z") || ret.equals("B") || ret.equals("C") || ret.equals("S") || ret.equals("I")) {
      int v;
      if (value.equalsIgnoreCase("true")) v = 1;
      else if (value.equalsIgnoreCase("false")) v = 0;
      else v = Integer.parseInt(value.trim());
      if (v >= -8 && v <= 7) ins.add(new ImmutableInstruction11n(Opcode.CONST_4, 0, v));
      else ins.add(new ImmutableInstruction31i(Opcode.CONST, 0, v));
      ins.add(new ImmutableInstruction11x(Opcode.RETURN, 0));
    } else if (ret.equals("J")) {
      long v = Long.parseLong(value.trim());
      ins.add(new ImmutableInstruction51l(Opcode.CONST_WIDE, 0, v));
      ins.add(new ImmutableInstruction11x(Opcode.RETURN_WIDE, 0));
      regs = Math.max(2, regs);
    } else if (ret.startsWith("L") || ret.startsWith("[")) {
      if (!value.equalsIgnoreCase("null"))
        throw new IOException("Only null is supported for object return types");
      ins.add(new ImmutableInstruction11n(Opcode.CONST_4, 0, 0));
      ins.add(new ImmutableInstruction11x(Opcode.RETURN_OBJECT, 0));
    } else {
      throw new IOException("Unsupported return type for constant patch: " + ret);
    }
    return new ImmutableMethodImplementation(regs, ins, Collections.emptyList(), Collections.emptyList());
  }

  private static byte[] readAll(File f) throws IOException {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (InputStream in = new FileInputStream(f)) { MainActivity.copy(in, out, 256L << 20); }
    return out.toByteArray();
  }
}
