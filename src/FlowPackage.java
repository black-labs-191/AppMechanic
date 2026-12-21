package com.blacklabs.appmechanic;

import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import java.io.*;
import java.security.*;
import java.security.cert.X509Certificate;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Packages only the bundled runtime and a validated visual project. */
public final class FlowPackage {
    private static final String ID="studio.local.blueprint", LABEL="Visual project name";
    // Only the two placeholders in our build-time AAPT2 manifest are variable.
    static byte[] manifest(byte[] template,String id,String label) throws IOException {
        ByteBuffer src=ByteBuffer.wrap(template).order(ByteOrder.LITTLE_ENDIAN);
        int count=src.getInt(16), start=src.getInt(28)+8, end=src.getInt(12)+8;
        Blueprint.require(src.getInt(8)==0x001c0001 && src.getInt(20)==0 && src.getInt(24)==0 &&
            count>0 && count<256 && end<=template.length,"Unexpected runtime manifest format");
        ByteBuffer b=ByteBuffer.allocate(template.length+512).order(ByteOrder.LITTLE_ENDIAN);
        b.put(template,0,start);
        boolean packageSet=false, nameSet=false;
        for(int i=0;i<count;i++){
            int pos=start+src.getInt(36+4*i);
            int length=src.getShort(pos)&0xffff;
            String text=new String(template,pos+2,2*length,StandardCharsets.UTF_16LE);
            if(ID.equals(text)){ text=id;packageSet=true; }
            else if(LABEL.equals(text)){ text=label;nameSet=true; }
            b.putInt(36+4*i,b.position()-start);
            b.putShort((short)text.length()).put(text.getBytes(StandardCharsets.UTF_16LE)).putShort((short)0);
        }
        Blueprint.require(packageSet && nameSet,"Missing manifest placeholders");
        while(b.position()%4!=0)b.put((byte)0);
        b.putInt(12,b.position()-8);
        b.put(template,end,template.length-end);
        b.putInt(4,b.position());
        return Arrays.copyOf(b.array(),b.position());
    }
    static String hash(File file) throws Exception {
        MessageDigest md=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){
            byte[] buf=new byte[32768];
            for(int n;(n=in.read(buf))!=-1;)md.update(buf,0,n);
        }
        StringBuilder out=new StringBuilder();
        for(byte b:md.digest())out.append(String.format(Locale.ROOT,"%02x",b&255));
        return out.toString();
    }
    private static void entry(ZipOutputStream z,String path,byte[] value) throws IOException {
        z.putNextEntry(new ZipEntry(path));
        z.write(value);
        z.closeEntry();
    }
    @SuppressWarnings("deprecation")
    static void build(File dir,byte[] template,byte[] runtime,String raw,PrivateKey key,X509Certificate certificate) throws Exception {
        JSONObject p=Blueprint.read(raw);
        File unsigned=new File(dir,"unsigned.apk"), output=new File(dir,"app.apk");
        Blueprint.require(unsigned.createNewFile() && !output.exists(),"Choose an unused build folder");
        try(ZipOutputStream z=new ZipOutputStream(new FileOutputStream(unsigned))){
            entry(z,"AndroidManifest.xml",manifest(template,"studio.local."+p.getString("id"),p.getString("name")));
            entry(z,"classes.dex",runtime);
            entry(z,"assets/project.json",raw.getBytes(StandardCharsets.UTF_8));
        }
        ApkSigner.SignerConfig signer=new ApkSigner.SignerConfig.Builder("local",key,
                Collections.singletonList(certificate)).build();
        new ApkSigner.Builder(Collections.singletonList(signer)).setInputApk(unsigned)
            .setOutputApk(output).setMinSdkVersion(26).setV1SigningEnabled(false)
            .setV2SigningEnabled(true).setV3SigningEnabled(false).setV4SigningEnabled(false).build().sign();
        ApkVerifier.Result verification=new ApkVerifier.Builder(output).setMinCheckedPlatformVersion(26).build().verify();
        Blueprint.require(verification.isVerified() && verification.isVerifiedUsingV2Scheme()
            && verification.getSignerCertificates().size()==1 &&
            Arrays.equals(verification.getSignerCertificates().get(0).getEncoded(),certificate.getEncoded()),
            "APK signature verification failed");
        if(!unsigned.delete())throw new IOException("Cannot clear build staging");
    }
}
