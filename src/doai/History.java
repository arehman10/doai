package doai;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.*;
import javax.crypto.*;
import javax.crypto.spec.*;

/** The subscription CLIs have no store option. Journal each prompt before sending and the final reply after it. */
final class History {
    static final Path ROOT=Library.HOME.resolve("Reviews");
    static final boolean WINDOWS=System.getProperty("os.name").startsWith("Windows");
    static final SecureRandom RNG=new SecureRandom();
    static final String POLICY="Cannot secure the local review log. No new request was started.";
    static final DateTimeFormatter TIME=DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);
    final Path root,keys;
    private volatile WinApi nativeApi;
    final boolean dpapi;
    History(){this(ROOT,Library.HOME.resolve("Keys"),Background.nativePlatform());}
    History(Path root,Path keys,boolean dpapi){this.root=root;this.keys=keys;this.dpapi=dpapi;}
    static boolean regular(Path p){return Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS);}
    static void directory(Path p)throws IOException{
        if(WINDOWS)Files.createDirectories(p);
        else Files.createDirectories(p,PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        if(!Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS))throw new IOException(POLICY);
        if(!WINDOWS)checkOwner(p);
    }
    static void checkOwner(Path p)throws IOException{
        UserPrincipal owner=Files.getOwner(p,LinkOption.NOFOLLOW_LINKS);
        UserPrincipal account=WINDOWS?p.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByName(System.getProperty("user.name")):
            Files.getOwner(Path.of(System.getProperty("user.home")));
        if(!owner.equals(account))throw new IOException(POLICY);
        if(WINDOWS){
            var view=Files.getFileAttributeView(p,AclFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);
            if(view==null||view.getAcl().isEmpty())throw new IOException(POLICY);
            for(AclEntry e:view.getAcl())if(e.type()==AclEntryType.ALLOW&&!owner.equals(e.principal()))throw new IOException(POLICY);
        }else{
            for(var mode:Files.getPosixFilePermissions(p,LinkOption.NOFOLLOW_LINKS))
                if(!mode.name().startsWith("OWNER_"))throw new IOException(POLICY);
        }
    }
    private synchronized byte[] key(boolean create,boolean old)throws IOException{
        directory(keys);Path p=keys.resolve(old?"history.key":"review-v1.key");
        if(create&&!Files.exists(p,LinkOption.NOFOLLOW_LINKS)){
            byte[] value=new byte[32];RNG.nextBytes(value);
            Path tmp=Files.createTempFile(keys,"history-",".part");
            try{
                if(WINDOWS){
                    var view=Files.getFileAttributeView(tmp,AclFileAttributeView.class,LinkOption.NOFOLLOW_LINKS);
                    if(view==null)throw new IOException(POLICY);
                    var acl=AclEntry.newBuilder().setType(AclEntryType.ALLOW).setPrincipal(Files.getOwner(tmp))
                        .setPermissions(EnumSet.allOf(AclEntryPermission.class)).build();
                    view.setAcl(List.of(acl));
                }else Files.setPosixFilePermissions(tmp,PosixFilePermissions.fromString("rw-------"));
                checkOwner(tmp);
                Files.write(tmp,value);
                try{Files.createLink(p,tmp);}catch(FileAlreadyExistsException skip){}
            }finally{Files.deleteIfExists(tmp);Arrays.fill(value,(byte)0);}
        }
        if(!regular(p)||Files.size(p)>128)throw new IOException("The local decryption key is missing.");
        checkOwner(p);byte[] raw=Files.readAllBytes(p);
        if(old)raw=Base64.getUrlDecoder().decode(raw);
        if(raw.length!=32)throw new IOException(POLICY);
        return raw;
    }
    private byte[] aes(byte[] data,boolean read)throws IOException,GeneralSecurityException{
        if(read&&data.length<29)throw new IOException("Incomplete encrypted record.");
        byte[] nonce=new byte[12],secret=key(!read,false);
        try{
            if(read)System.arraycopy(data,0,nonce,0,12);else RNG.nextBytes(nonce);
            Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
            c.init(read?Cipher.DECRYPT_MODE:Cipher.ENCRYPT_MODE,new SecretKeySpec(secret,"AES"),new GCMParameterSpec(128,nonce));
            c.updateAAD("DoAI/review-v1".getBytes(StandardCharsets.US_ASCII));
            if(read)return c.doFinal(data,12,data.length-12);
            byte[] encrypted=c.doFinal(data);
            return ByteBuffer.allocate(12+encrypted.length).put(nonce).put(encrypted).array();
        }finally{Arrays.fill(secret,(byte)0);}
    }
    /** Read existing portable logs without a third-party runtime. Verify the MAC before decryption. */
    private byte[] legacy(byte[] data)throws IOException,GeneralSecurityException{
        byte[] token=Base64.getUrlDecoder().decode(data),secret=key(false,true);
        try{
            int n=token.length-32;
            if(n<41||token[0]!=(byte)0x80)throw new IOException("Unrecognized history format.");
            Mac h=Mac.getInstance("HmacSHA256");h.init(new SecretKeySpec(secret,0,16,"HmacSHA256"));
            h.update(token,0,n);
            if(!MessageDigest.isEqual(h.doFinal(),Arrays.copyOfRange(token,n,token.length)))throw new IOException("This record was changed.");
            Cipher c=Cipher.getInstance("AES/CBC/PKCS5Padding");
            c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(secret,16,16,"AES"),new IvParameterSpec(token,9,16));
            return c.doFinal(token,25,n-25);
        }finally{Arrays.fill(secret,(byte)0);}
    }
    private synchronized byte[] win(byte[] bytes,boolean read)throws Exception{
        if(!dpapi)throw new IOException("Windows DPAPI requires the same user and a Java 21+ Windows runtime.");
        if(nativeApi==null)nativeApi=new WinApi();
        return nativeApi.crypt(bytes,read);
    }
    Path next(String name)throws IOException{
        directory(root);
        Path folder=root.resolve(Catalogue.hex("SHA-256",name.getBytes(StandardCharsets.UTF_8)).substring(0,16));
        directory(folder);
        return folder.resolve(TIME.format(Instant.now())+"-"+UUID.randomUUID().toString().substring(0,12)+(dpapi?".json.dpapi":".json.gcm"));
    }
    void write(Path path,Map<String,Object> record)throws Exception{
        if(!root.equals(path.getParent().getParent()))throw new IOException(POLICY);
        byte[] raw=Json.encode(record).getBytes(StandardCharsets.UTF_8);
        byte[] encrypted=dpapi?win(raw,false):aes(raw,false);
        Path tmp=Files.createTempFile(path.getParent(),".doai-",".part");
        try{
            Files.write(tmp,encrypted);
            Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(tmp);}
    }
    Map<String,Object> read(Path p)throws Exception{
        if(!root.equals(p.getParent().getParent())||!regular(p)||!Files.isDirectory(p.getParent(),LinkOption.NOFOLLOW_LINKS)||Files.size(p)>12000000)
            throw new IOException("Cannot open this review file.");
        byte[] b=Files.readAllBytes(p);
        byte[] raw=p.toString().endsWith(".dpapi")?win(b,true):p.toString().endsWith(".fernet")?legacy(b):aes(b,true);
        return Json.object(new String(raw,StandardCharsets.UTF_8));
    }
    List<Path> list()throws IOException{
        if(!Files.isDirectory(root,LinkOption.NOFOLLOW_LINKS))return List.of();
        try(var walk=Files.walk(root,2)){
            return walk.filter(p->root.equals(p.getParent().getParent())&&regular(p)&&p.getFileName().toString().matches(".+\\.json\\.(dpapi|gcm|fernet)"))
                .sorted(Comparator.comparing((Path p)->p.getFileName().toString()).reversed()).collect(Collectors.toList());
        }
    }
}
