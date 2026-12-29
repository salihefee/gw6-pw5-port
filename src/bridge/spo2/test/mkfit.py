# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

"""Makes Fit.java (reads our records) from Fitbit's own decompiled code; keep the result out of the project (Google's code).
jadx -q --no-res --show-bad-code -d <dir> research/gap/apk/com.fitbit.FitbitMobile.apk ; python3 -I mkfit.py <dir>/sources/defpackage <out dir> ; javac -d <out dir> <out dir>/Fit.java"""

import re, sys, os

D, O = sys.argv[1] + "/", sys.argv[2]
os.makedirs(O, exist_ok=True)
v = open(D + "ver.java").read()
g = lambda s: re.search(
    r"    (?:public|private) static " + re.escape(s) + r".*?\n    }\n", v, re.S
)[0]
body = "".join(
    g(s)
    for s in ("byte h(", "Instant j(", "List l(", "short m(", "boolean n(", "ajbq v(")
)
L = {
    n: re.search(r"afmk\.am\(([^)]*)\)", open(D + n + ".java").read())[1]
    for n in ("abps", "abpu")
}
bw = re.search(
    r"    public static byte\[\] bW\(.*?\n    }\n", open(D + "afmk.java").read(), re.S
)[0].replace(
    "bR(i2, bArr.length);",
    "if (i2 > bArr.length) throw new IndexOutOfBoundsException();",
)
open(O + "/Fit.java", "w").write(
    "import java.util.*; import java.nio.*; import java.time.*;\nclass ajbq { Object a,b; ajbq(Object x,Object y){a=x;b=y;} }\nclass afmk {"
    + bw
    + "}\nclass ver {"
    + body
    + "}\npublic class Fit { static final List M=Arrays.asList("
    + L["abps"]
    + "), S=Arrays.asList("
    + L["abpu"]
    + """);
 public static void main(String[] x){ Scanner s=new Scanner(System.in); StringBuilder o=new StringBuilder(); while(s.hasNext()){ int kind=s.nextInt(), size=s.nextInt(), n=s.nextInt(); String h=s.next(); byte[] p=new byte[h.length()/2]; for(int i=0;i<p.length;i++)p[i]=(byte)Integer.parseInt(h.substring(2*i,2*i+2),16);
  for(int i=0;i<n;i++){ byte[] b=afmk.bW(p,i*size,size+i*size); if(kind==7){ List l=ver.l(afmk.bW(b,4,size),M); o.append("M "+ver.j(afmk.bW(b,0,4),true).getEpochSecond()+" "+ver.m((byte[])l.get(0))+" "+ver.h((byte[])l.get(1))+" "+ver.n((byte[])l.get(2))+" "+ver.h((byte[])l.get(4))+"\\n"); }
   else { List l=ver.l(afmk.bW(b,8,size),S); o.append("S "+ver.j(afmk.bW(b,0,4),true).getEpochSecond()+" "+ver.j(afmk.bW(b,4,8),true).getEpochSecond()); for(Object q:l)o.append(" "+ver.m((byte[])q)); o.append("\\n"); } } } System.out.print(o); } }
"""
)
